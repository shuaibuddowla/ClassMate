export interface AcademicTerm {
  year: 1 | 2 | 3 | 4;
  semester: 1 | 2;
}

export function ordinal(n: number): string {
  if (n === 1) return "1st";
  if (n === 2) return "2nd";
  if (n === 3) return "3rd";
  return `${n}th`;
}

export function toYearSemester(semesterNumber?: number | null): AcademicTerm {
  const safe = Math.min(8, Math.max(1, Number(semesterNumber) || 1));
  return {
    year: (Math.floor((safe - 1) / 2) + 1) as 1 | 2 | 3 | 4,
    semester: (((safe - 1) % 2) + 1) as 1 | 2,
  };
}

export function toSemesterNumber(year: number, semester: number): number {
  const safeYear = Math.min(4, Math.max(1, Number(year) || 1));
  const safeSem = Math.min(2, Math.max(1, Number(semester) || 1));
  return (safeYear - 1) * 2 + safeSem;
}

/** e.g. 3 -> "2nd Year, 1st Semester" */
export function formatYearSemester(semesterNumber?: number | null): string {
  if (!semesterNumber || semesterNumber < 1 || semesterNumber > 8) return "";
  const { year, semester } = toYearSemester(semesterNumber);
  return `${ordinal(year)} Year, ${ordinal(semester)} Semester`;
}

/** e.g. 3 -> "2nd Year · 1st Sem" */
export function formatYearSemesterShort(semesterNumber?: number | null): string {
  if (!semesterNumber || semesterNumber < 1 || semesterNumber > 8) return "";
  const { year, semester } = toYearSemester(semesterNumber);
  return `${ordinal(year)} Year · ${ordinal(semester)} Sem`;
}

/** e.g. 3 -> "Y2 S1" */
export function formatYearSemesterTag(semesterNumber?: number | null): string {
  if (!semesterNumber || semesterNumber < 1 || semesterNumber > 8) return "";
  const { year, semester } = toYearSemester(semesterNumber);
  return `Y${year} S${semester}`;
}

export const ALL_YEAR_SEMESTER_OPTIONS = [1, 2, 3, 4, 5, 6, 7, 8].map((n) => ({
  value: String(n),
  label: formatYearSemester(n),
}));
