/** The database stores the email cohort's ending year; display as full 4-digit range (e.g. 2023–2024). */
export function academicSession(value: unknown): string {
  if (value == null || value === "" || value === "null") return "—";
  const text = String(value).trim();
  const fullRange = /^(\d{4})\s*[-–]\s*(\d{4})$/.exec(text);
  if (fullRange) return `${fullRange[1]}–${fullRange[2]}`;
  const shortRange = /^(\d{2})\s*[-–]\s*(\d{2})$/.exec(text);
  if (shortRange) return `20${shortRange[1]}–20${shortRange[2]}`;
  const end = Number(text);
  if (!Number.isInteger(end) || end < 0 || end > 99) return "—";
  const endYear = 2000 + end;
  return `${endYear - 1}–${endYear}`;
}

export function sessionEnd(value: unknown): number {
  const text = String(value).trim();
  const fullRange = /^(\d{4})\s*[-–]\s*(\d{4})$/.exec(text);
  if (fullRange) {
    const startYear = Number(fullRange[1]);
    const endYear = Number(fullRange[2]);
    if (endYear === startYear + 1 && endYear >= 2000 && endYear <= 2099) {
      return endYear - 2000;
    }
    throw new Error("Enter an academic session such as 2024-2025.");
  }
  const range = /^(\d{2})-(\d{2})$/.exec(text);
  const end = Number(range ? range[2] : text);
  if (
    !/^\d{1,2}$/.test(range ? range[2] : text) ||
    end > 99 ||
    (range && Number(range[1]) !== (end + 99) % 100)
  )
    throw new Error("Enter an academic session such as 2024-2025.");
  return end;
}
