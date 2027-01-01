/** Formats seconds as m:ss.mmm (e.g. 75.5 → "1:15.500"). Non-finite or negative → "0:00.000". */
export function formatTimeSec(tSec: number): string {
  const safeSec = Number.isFinite(tSec) && tSec > 0 ? tSec : 0;
  const totalMs = Math.round(safeSec * 1000);
  const minutes = Math.floor(totalMs / 60_000);
  const seconds = Math.floor((totalMs % 60_000) / 1000);
  const ms = totalMs % 1000;
  return `${String(minutes)}:${String(seconds).padStart(2, '0')}.${String(ms).padStart(3, '0')}`;
}
