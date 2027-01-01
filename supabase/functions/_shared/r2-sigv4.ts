// Lightweight Web-Crypto AWS SigV4 signer & presigner for Cloudflare R2.
// Avoids @aws-sdk/client-s3 + @smithy/node-http-handler isolate memory spikes on Deno Edge.

const encoder = new TextEncoder();

function toHex(buffer: ArrayBuffer): string {
  const bytes = new Uint8Array(buffer);
  let out = "";
  for (let i = 0; i < bytes.length; i++) {
    out += bytes[i].toString(16).padStart(2, "0");
  }
  return out;
}

async function sha256Hex(data: string | Uint8Array): Promise<string> {
  const bytes = typeof data === "string" ? encoder.encode(data) : data;
  return toHex(await crypto.subtle.digest("SHA-256", bytes as BufferSource));
}

async function hmacRaw(key: ArrayBuffer | Uint8Array, message: string): Promise<ArrayBuffer> {
  const cryptoKey = await crypto.subtle.importKey(
    "raw",
    key as BufferSource,
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"],
  );
  return crypto.subtle.sign("HMAC", cryptoKey, encoder.encode(message));
}

async function deriveSigningKey(secretAccessKey: string, dateStamp: string, region = "auto", service = "s3"): Promise<ArrayBuffer> {
  const kDate = await hmacRaw(encoder.encode(`AWS4${secretAccessKey}`), dateStamp);
  const kRegion = await hmacRaw(kDate, region);
  const kService = await hmacRaw(kRegion, service);
  return hmacRaw(kService, "aws4_request");
}

function rfc3986Encode(str: string): string {
  return encodeURIComponent(str).replace(
    /[!'()*]/g,
    (c) => `%${c.charCodeAt(0).toString(16).toUpperCase()}`,
  );
}

function encodeS3Path(bucket: string, objectKey?: string): string {
  const b = rfc3986Encode(bucket);
  if (!objectKey) return `/${b}`;
  const parts = objectKey.split("/").map(rfc3986Encode).join("/");
  return `/${b}/${parts}`;
}

function formatAmzDates(now = new Date()): { amzDate: string; dateStamp: string } {
  const iso = now.toISOString().replace(/[:-]|\.\d{3}/g, "");
  return {
    amzDate: iso, // YYYYMMDDTHHMMSSZ
    dateStamp: iso.slice(0, 8), // YYYYMMDD
  };
}

export interface R2Credentials {
  accountId: string;
  accessKeyId: string;
  secretAccessKey: string;
}

export async function presignR2Url(opts: {
  creds: R2Credentials;
  method: "GET" | "PUT" | "HEAD" | "DELETE";
  bucket: string;
  key?: string;
  expiresIn?: number;
  queryParams?: Record<string, string>;
}): Promise<string> {
  const { creds, method, bucket, key, expiresIn = 3600, queryParams = {} } = opts;
  const host = `${creds.accountId}.r2.cloudflarestorage.com`;
  const canonicalUri = encodeS3Path(bucket, key);
  const { amzDate, dateStamp } = formatAmzDates();
  const credentialScope = `${dateStamp}/auto/s3/aws4_request`;

  const allQuery: Record<string, string> = {
    ...queryParams,
    "X-Amz-Algorithm": "AWS4-HMAC-SHA256",
    "X-Amz-Credential": `${creds.accessKeyId}/${credentialScope}`,
    "X-Amz-Date": amzDate,
    "X-Amz-Expires": String(expiresIn),
    "X-Amz-SignedHeaders": "host",
  };

  const canonicalQuery = Object.keys(allQuery)
    .sort()
    .map((k) => `${rfc3986Encode(k)}=${rfc3986Encode(allQuery[k])}`)
    .join("&");

  const canonicalHeaders = `host:${host}\n`;
  const canonicalRequest = [
    method,
    canonicalUri,
    canonicalQuery,
    canonicalHeaders,
    "host",
    "UNSIGNED-PAYLOAD",
  ].join("\n");

  const stringToSign = [
    "AWS4-HMAC-SHA256",
    amzDate,
    credentialScope,
    await sha256Hex(canonicalRequest),
  ].join("\n");

  const signingKey = await deriveSigningKey(creds.secretAccessKey, dateStamp);
  const signature = toHex(await hmacRaw(signingKey, stringToSign));

  return `https://${host}${canonicalUri}?${canonicalQuery}&X-Amz-Signature=${signature}`;
}

export async function signedR2Fetch(opts: {
  creds: R2Credentials;
  method: "GET" | "PUT" | "HEAD" | "DELETE";
  bucket: string;
  key?: string;
  queryParams?: Record<string, string>;
  body?: string | Uint8Array;
  contentType?: string;
  timeoutMs?: number;
}): Promise<Response> {
  const {
    creds,
    method,
    bucket,
    key,
    queryParams = {},
    body,
    contentType,
    timeoutMs = 10_000,
  } = opts;
  const host = `${creds.accountId}.r2.cloudflarestorage.com`;
  const canonicalUri = encodeS3Path(bucket, key);
  const { amzDate, dateStamp } = formatAmzDates();
  const credentialScope = `${dateStamp}/auto/s3/aws4_request`;

  const payloadHash = body !== undefined ? await sha256Hex(body) : await sha256Hex("");

  const canonicalQuery = Object.keys(queryParams)
    .sort()
    .map((k) => `${rfc3986Encode(k)}=${rfc3986Encode(queryParams[k])}`)
    .join("&");

  const headersToSign: Record<string, string> = {
    host,
    "x-amz-content-sha256": payloadHash,
    "x-amz-date": amzDate,
  };
  if (contentType) {
    headersToSign["content-type"] = contentType;
  }

  const sortedHeaderKeys = Object.keys(headersToSign).sort();
  const canonicalHeaders = sortedHeaderKeys
    .map((k) => `${k}:${headersToSign[k].trim()}\n`)
    .join("");
  const signedHeaders = sortedHeaderKeys.join(";");

  const canonicalRequest = [
    method,
    canonicalUri,
    canonicalQuery,
    canonicalHeaders,
    signedHeaders,
    payloadHash,
  ].join("\n");

  const stringToSign = [
    "AWS4-HMAC-SHA256",
    amzDate,
    credentialScope,
    await sha256Hex(canonicalRequest),
  ].join("\n");

  const signingKey = await deriveSigningKey(creds.secretAccessKey, dateStamp);
  const signature = toHex(await hmacRaw(signingKey, stringToSign));

  const authorization = `AWS4-HMAC-SHA256 Credential=${creds.accessKeyId}/${credentialScope}, SignedHeaders=${signedHeaders}, Signature=${signature}`;

  const reqHeaders = new Headers({
    Authorization: authorization,
    "x-amz-content-sha256": payloadHash,
    "x-amz-date": amzDate,
  });
  if (contentType) {
    reqHeaders.set("Content-Type", contentType);
  }

  const url = canonicalQuery
    ? `https://${host}${canonicalUri}?${canonicalQuery}`
    : `https://${host}${canonicalUri}`;

  return fetch(url, {
    method,
    headers: reqHeaders,
    body: body !== undefined ? (body as BodyInit) : undefined,
    signal: AbortSignal.timeout(timeoutMs),
  });
}
