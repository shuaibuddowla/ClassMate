// On-device voice dictation powered by Telegram's open-source TinyASR (WASM + INT4 + Silero VAD).
// Downloads the compact language pack once per browser (cached in Cache API) and runs locally
// inside a dedicated Web Worker with zero server cost and zero API keys.

export type TinyAsrLang = "en" | "bn";

export interface TinyAsrWord {
  text: string;
  start?: number;
  end?: number;
  join?: boolean;
}

export interface TinyAsrCallbacks {
  onStatus?: (status: string, progress?: number) => void;
  onTranscript?: (committed: string, partial: string) => void;
  onError?: (message: string) => void;
}

const CACHE_NAME = "classmate-tinyasr-v1";
const WASM_URL = "https://dkaraush.github.io/tinyasr/web/tinyasr.wasm";
const VAD_URL = "https://dkaraush.github.io/tinyasr/models/silero_vad.onnx.gz";

const MODEL_PACKS: Record<
  TinyAsrLang,
  { file: string; url: string; label: string; approxMb: string }
> = {
  en: {
    file: "en-ru-uk.tzf",
    url: "https://dkaraush.github.io/tinyasr/models/en-ru-uk.tzf.gz",
    label: "English",
    approxMb: "33 MB",
  },
  bn: {
    file: "gu-bn-pa-si-or-as.tzf",
    url: "https://dkaraush.github.io/tinyasr/models/gu-bn-pa-si-or-as.tzf.gz",
    label: "বাংলা",
    approxMb: "38 MB",
  },
};

const WORKER_SOURCE = `
let MEM = null;
let x = null;
const models = {};
const BEAM = 1;
let S = 0, M = 0;
let vad = null;

const mem = () => new Uint8Array(MEM.buffer);
function str(p) {
  if (!p) return null;
  const m = mem();
  let e = p;
  while (m[e]) e++;
  return new TextDecoder().decode(m.slice(p, e));
}
function put(b) {
  const p = x.tinyasr_alloc(b.length);
  mem().set(b, p);
  return [p, b.length];
}
function cstr(s) {
  return put(new TextEncoder().encode(s + "\\0"));
}
function free(pair) {
  x.tinyasr_dealloc(pair[0], pair[1]);
}
function withPcm(a, f) {
  const p = x.tinyasr_alloc(a.length * 4);
  new Float32Array(MEM.buffer, p, a.length).set(a);
  try { return f(p); } finally { x.tinyasr_dealloc(p, a.length * 4); }
}
function load(file, buf) {
  if (models[file]) return;
  const a = put(new Uint8Array(buf));
  const v = put(vad);
  const err = x.tinyasr_alloc(256);
  const m = x.tinyasr_load(a[0], a[1], v[0], v[1], err, 256);
  free(a);
  free(v);
  const e = str(err);
  x.tinyasr_dealloc(err, 256);
  if (!m) throw new Error(e || "Could not load model " + file);
  models[file] = m;
}
function newSession(lang) {
  const l = cstr(lang || "");
  const err = x.tinyasr_alloc(512);
  mem()[err] = 0;
  const p = x.tinyasr_session_new(M, l[0], x.tinyasr_clock(), BEAM, 0, err, 512);
  const e = str(err);
  free(l);
  x.tinyasr_dealloc(err, 512);
  if (!p) throw new Error(e || "Could not start TinyASR session");
  return p;
}
function finishSession() {
  if (!S) return;
  const raw = str(x.tinyasr_session_finish(S));
  postMessage({ type: "events", ev: raw ? JSON.parse(raw) : [], final: true });
  x.tinyasr_session_free(S);
  S = 0;
}

onmessage = async (ev) => {
  const m = ev.data;
  try {
    if (m.type === "init") {
      vad = new Uint8Array(m.vad);
      const now = () => performance.now() / 1000;
      const ex = new WebAssembly.Instance(new WebAssembly.Module(m.wasm), { env: { now } }).exports;
      MEM = ex.memory;
      x = ex;
      postMessage({ type: "ready" });
    } else if (m.type === "model") {
      load(m.file, m.buf);
      postMessage({ type: "loaded", file: m.file });
    } else if (m.type === "start") {
      if (S) {
        x.tinyasr_session_free(S);
        S = 0;
      }
      M = models[m.file];
      if (!M) throw new Error("Model not loaded: " + m.file);
      S = newSession(m.lang);
      postMessage({ type: "started" });
    } else if (m.type === "audio") {
      if (S) {
        const raw = str(withPcm(m.x, (p) => x.tinyasr_session_push(S, p, m.x.length)));
        if (raw) {
          postMessage({ type: "events", ev: JSON.parse(raw) });
        }
      }
    } else if (m.type === "stop") {
      finishSession();
    }
  } catch (err) {
    postMessage({ type: "error", message: (err && err.message) ? err.message : String(err) });
  }
};
`;

function wordsToText(words: TinyAsrWord[]): string {
  if (!Array.isArray(words) || words.length === 0) return "";
  return words
    .map((w, i) => {
      if (w.text === "\n" || w.text === "\n\n") return w.text;
      return (i > 0 && !w.join ? " " : "") + w.text;
    })
    .join("");
}

async function gunzip(buf: ArrayBuffer): Promise<ArrayBuffer> {
  if (typeof DecompressionStream === "undefined") {
    throw new Error("This browser does not support gzip decompression for TinyASR.");
  }
  const stream = new Response(buf).body?.pipeThrough(new DecompressionStream("gzip"));
  if (!stream) throw new Error("Could not decompress TinyASR asset.");
  return await new Response(stream).arrayBuffer();
}

async function fetchCachedBytes(
  url: string,
  onProgress?: (ratio: number) => void,
): Promise<ArrayBuffer> {
  const canCache = typeof caches !== "undefined";
  if (canCache) {
    try {
      const cache = await caches.open(CACHE_NAME);
      const hit = await cache.match(url);
      if (hit) {
        onProgress?.(1);
        return await hit.arrayBuffer();
      }
    } catch {
      // Ignore cache lookup errors and fetch directly
    }
  }

  const res = await fetch(url);
  if (!res.ok) {
    throw new Error(`Download failed (${res.status}) for ${url}`);
  }

  const total = Number(res.headers.get("content-length") || 0);
  let bytes: ArrayBuffer;

  if (res.body && total > 0 && onProgress) {
    const reader = res.body.getReader();
    const chunks: Uint8Array[] = [];
    let received = 0;
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      if (value) {
        chunks.push(value);
        received += value.byteLength;
        onProgress(Math.min(1, received / total));
      }
    }
    const merged = new Uint8Array(received);
    let offset = 0;
    for (const c of chunks) {
      merged.set(c, offset);
      offset += c.byteLength;
    }
    bytes = merged.buffer;
  } else {
    bytes = await res.arrayBuffer();
    onProgress?.(1);
  }

  if (canCache) {
    try {
      const cache = await caches.open(CACHE_NAME);
      await cache.put(
        url,
        new Response(bytes.slice(0), {
          headers: { "content-type": "application/octet-stream" },
        }),
      );
    } catch {
      // Ignore quota/storage errors
    }
  }

  return bytes;
}

function downsampleTo16k(input: Float32Array, inputRate: number): Float32Array {
  const targetRate = 16000;
  if (inputRate === targetRate) return input;
  const ratio = inputRate / targetRate;
  const outLength = Math.floor(input.length / ratio);
  const out = new Float32Array(outLength);
  for (let i = 0; i < outLength; i++) {
    const start = Math.floor(i * ratio);
    const end = Math.min(input.length, Math.floor((i + 1) * ratio));
    let sum = 0;
    let count = 0;
    for (let j = start; j < end; j++) {
      sum += input[j];
      count++;
    }
    out[i] = count > 0 ? sum / count : 0;
  }
  return out;
}

export class TinyAsrController {
  private worker: Worker | null = null;
  private workerUrl: string | null = null;
  private ready = false;
  private loadedModels = new Set<string>();
  private stream: MediaStream | null = null;
  private audioCtx: AudioContext | null = null;
  private sourceNode: MediaStreamAudioSourceNode | null = null;
  private procNode: ScriptProcessorNode | null = null;
  private committedWords: TinyAsrWord[] = [];
  private activeCallbacks: TinyAsrCallbacks | null = null;
  private pendingInit: Promise<void> | null = null;
  private pendingModelLoads = new Map<string, { resolve: () => void; reject: (err: Error) => void }>();
  private pendingStart: { resolve: () => void; reject: (err: Error) => void } | null = null;
  private pendingStop: (() => void) | null = null;
  private active = false;
  private cancelled = false;

  private ensureWorker(): Promise<void> {
    if (this.ready && this.worker) return Promise.resolve();
    if (this.pendingInit) return this.pendingInit;

    this.pendingInit = new Promise<void>(async (resolve, reject) => {
      try {
        this.activeCallbacks?.onStatus?.("Loading TinyASR engine…", 0.05);
        const [wasmBuf, vadGz] = await Promise.all([
          fetchCachedBytes(WASM_URL),
          fetchCachedBytes(VAD_URL),
        ]);
        const vadBuf = await gunzip(vadGz);

        const blob = new Blob([WORKER_SOURCE], { type: "text/javascript" });
        this.workerUrl = URL.createObjectURL(blob);
        const worker = new Worker(this.workerUrl);
        this.worker = worker;

        worker.onmessage = (ev) => {
          const m = ev.data;
          if (m.type === "ready") {
            this.ready = true;
            resolve();
          } else if (m.type === "loaded") {
            this.loadedModels.add(m.file);
            const entry = this.pendingModelLoads.get(m.file);
            if (entry) {
              this.pendingModelLoads.delete(m.file);
              entry.resolve();
            }
          } else if (m.type === "started") {
            this.pendingStart?.resolve();
            this.pendingStart = null;
          } else if (m.type === "events") {
            let openW: TinyAsrWord[] = [];
            let tailW: TinyAsrWord[] = [];
            for (const e of m.ev || []) {
              if (e.type === "commit") {
                this.committedWords.push(...(e.words || []));
              } else if (e.type === "replace") {
                this.committedWords = [...(e.words || [])];
              } else if (e.type === "partial") {
                openW = e.open || [];
                tailW = e.tail || [];
              }
            }
            const committedText = wordsToText(this.committedWords).trim();
            const partialText = wordsToText([...openW, ...tailW]).trim();
            this.activeCallbacks?.onTranscript?.(committedText, partialText);
            if (m.final) {
              this.pendingStop?.();
              this.pendingStop = null;
            }
          } else if (m.type === "error") {
            const msg = m.message || "TinyASR error";
            const err = new Error(msg);
            // Reject any awaiting model load or start promise immediately so UI never hangs
            for (const [, entry] of this.pendingModelLoads) {
              entry.reject(err);
            }
            this.pendingModelLoads.clear();
            if (this.pendingStart) {
              this.pendingStart.reject(err);
              this.pendingStart = null;
            }
            if (this.pendingStop) {
              this.pendingStop();
              this.pendingStop = null;
            }
            this.activeCallbacks?.onError?.(msg);
          }
        };

        worker.onerror = (err) => {
          const msg = err.message || "TinyASR worker failed.";
          this.activeCallbacks?.onError?.(msg);
          reject(new Error(msg));
        };

        worker.postMessage({ type: "init", wasm: wasmBuf, vad: vadBuf }, [wasmBuf, vadBuf]);
      } catch (err) {
        this.pendingInit = null;
        reject(err);
      }
    });

    return this.pendingInit;
  }

  private async ensureModel(lang: TinyAsrLang): Promise<string> {
    const pack = MODEL_PACKS[lang];
    if (this.loadedModels.has(pack.file)) return pack.file;

    this.activeCallbacks?.onStatus?.(
      `Downloading TinyASR ${pack.label} (${pack.approxMb})…`,
      0,
    );
    const gzBuf = await fetchCachedBytes(pack.url, (ratio) => {
      const pct = Math.round(ratio * 100);
      this.activeCallbacks?.onStatus?.(
        pct < 100
          ? `Downloading TinyASR ${pack.label}… ${pct}%`
          : `Unpacking TinyASR ${pack.label}…`,
        ratio,
      );
    });
    const rawBuf = await gunzip(gzBuf);

    await new Promise<void>((resolve, reject) => {
      const timer = setTimeout(() => {
        this.pendingModelLoads.delete(pack.file);
        reject(new Error(`Timed out loading TinyASR ${pack.label} model.`));
      }, 30000);
      this.pendingModelLoads.set(pack.file, {
        resolve: () => {
          clearTimeout(timer);
          resolve();
        },
        reject: (err) => {
          clearTimeout(timer);
          reject(err);
        },
      });
      this.worker?.postMessage({ type: "model", file: pack.file, buf: rawBuf }, [rawBuf]);
    });
    return pack.file;
  }

  async start(lang: TinyAsrLang, callbacks: TinyAsrCallbacks): Promise<void> {
    if (this.active) await this.stop();
    this.cancelled = false;
    this.activeCallbacks = callbacks;
    this.committedWords = [];

    if (typeof window === "undefined" || !navigator.mediaDevices?.getUserMedia) {
      throw new Error("Microphone access is not available in this browser.");
    }

    // 1. Request microphone IMMEDIATELY inside the click gesture (before any async download!)
    callbacks.onStatus?.("Requesting microphone permission…");
    let stream: MediaStream;
    try {
      stream = await navigator.mediaDevices.getUserMedia({
        audio: {
          channelCount: 1,
          echoCancellation: true,
          noiseSuppression: true,
          autoGainControl: true,
        },
      });
    } catch (err: any) {
      const msg =
        err?.name === "NotAllowedError"
          ? "Microphone permission was denied. Allow mic access in browser settings."
          : err?.name === "NotFoundError"
          ? "No microphone found on this device."
          : err?.message || "Could not access microphone.";
      throw new Error(msg);
    }

    if (this.cancelled) {
      stream.getTracks().forEach((t) => t.stop());
      return;
    }
    this.stream = stream;

    try {
      await this.ensureWorker();
      if (this.cancelled) {
        this.cleanupAudio();
        return;
      }

      const modelFile = await this.ensureModel(lang);
      if (this.cancelled) {
        this.cleanupAudio();
        return;
      }

      await new Promise<void>((resolve, reject) => {
        const timer = setTimeout(() => {
          this.pendingStart = null;
          reject(new Error("Timed out starting TinyASR session."));
        }, 15000);
        this.pendingStart = {
          resolve: () => {
            clearTimeout(timer);
            resolve();
          },
          reject: (err) => {
            clearTimeout(timer);
            reject(err);
          },
        };
        this.worker?.postMessage({ type: "start", file: modelFile, lang });
      });

      const AudioCtx =
        window.AudioContext ||
        (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
      const audioCtx = new AudioCtx();
      if (audioCtx.state === "suspended") {
        await audioCtx.resume();
      }
      this.audioCtx = audioCtx;
      const source = audioCtx.createMediaStreamSource(stream);
      this.sourceNode = source;

      // ScriptProcessorNode provides broad compatibility across Safari, Chrome, Edge, Firefox
      const proc = audioCtx.createScriptProcessor(4096, 1, 1);
      this.procNode = proc;
      proc.onaudioprocess = (ev) => {
        if (!this.active || !this.worker) return;
        const input = ev.inputBuffer.getChannelData(0);
        const pcm16k = downsampleTo16k(input, audioCtx.sampleRate);
        const copy = new Float32Array(pcm16k);
        this.worker.postMessage({ type: "audio", x: copy }, [copy.buffer]);
      };

      source.connect(proc);
      proc.connect(audioCtx.destination);

      this.active = true;
      callbacks.onStatus?.(`TinyASR (${MODEL_PACKS[lang].label}) listening…`);
    } catch (err) {
      this.cleanupAudio();
      throw err;
    }
  }

  private cleanupAudio(): void {
    try {
      this.procNode?.disconnect();
      this.sourceNode?.disconnect();
      this.stream?.getTracks().forEach((t) => t.stop());
      void this.audioCtx?.close();
    } catch {
      // Ignore cleanup errors
    }
    this.procNode = null;
    this.sourceNode = null;
    this.stream = null;
    this.audioCtx = null;
  }

  async stop(): Promise<string> {
    this.cancelled = true;
    if (!this.active && !this.stream) {
      this.activeCallbacks?.onStatus?.("");
      return wordsToText(this.committedWords).trim();
    }
    this.active = false;
    this.cleanupAudio();

    if (this.worker) {
      await new Promise<void>((resolve) => {
        const timer = setTimeout(resolve, 2500);
        this.pendingStop = () => {
          clearTimeout(timer);
          resolve();
        };
        this.worker?.postMessage({ type: "stop" });
      });
    }

    const finalText = wordsToText(this.committedWords).trim();
    this.activeCallbacks?.onStatus?.("");
    return finalText;
  }

  dispose(): void {
    void this.stop();
    try {
      this.worker?.terminate();
    } catch {
      // Ignore
    }
    if (this.workerUrl) {
      URL.revokeObjectURL(this.workerUrl);
      this.workerUrl = null;
    }
    this.worker = null;
    this.ready = false;
    this.loadedModels.clear();
  }
}

export const TINYASR_LANGS: Array<{ id: TinyAsrLang; label: string }> = [
  { id: "en", label: "EN" },
  { id: "bn", label: "বাংলা" },
];
