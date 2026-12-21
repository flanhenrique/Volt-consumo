const DEFAULT_CYCLE = Object.freeze({ start: 1, end: 31 });

export function normalizeCycle(value) {
  const start = Number(value?.start);
  const end = Number(value?.end);
  return Number.isInteger(start) && Number.isInteger(end) && start >= 1 && start <= 31 && end >= 1 && end <= 31
    ? { start, end }
    : { ...DEFAULT_CYCLE };
}

export function loadCycleState(user) {
  const cycles = user?.user_metadata?.cycles || {};
  return { energy: normalizeCycle(cycles.energy), water: normalizeCycle(cycles.water) };
}

export function getCycleContext(preference, now = new Date()) {
  const exact = exactCycleContext(preference);
  if (exact) return exact;

  const cycle = normalizeCycle(preference);
  const today = new Date(now);
  today.setHours(0, 0, 0, 0);
  let start = occurrenceOnOrBefore(today, cycle.start);
  let nextStart = cycleDate(start.getFullYear(), start.getMonth() + 1, cycle.start, false);
  let end = recurringCycleEnd(start, nextStart, cycle.end);
  if (now > end) {
    start = nextStart;
    nextStart = cycleDate(start.getFullYear(), start.getMonth() + 1, cycle.start, false);
    end = recurringCycleEnd(start, nextStart, cycle.end);
  }
  const previousStart = cycleDate(start.getFullYear(), start.getMonth() - 1, cycle.start, false);
  return {
    preference: cycle,
    current: { start, end },
    previous: { start: previousStart, end: recurringCycleEnd(previousStart, start, cycle.end) },
    upcoming: now < start,
    label: formatRange(start, end)
  };
}

function recurringCycleEnd(start, nextStart, endDay) {
  return new Date(Math.min(+occurrenceAfter(start, endDay), +nextStart - 1));
}

export function consumptionWithinCycle(readings, range) {
  return measureCycleConsumption(readings, range).consumption;
}

export function measureCycleConsumption(readings, range, now = new Date()) {
  const fixedConsumption = finiteOrNull(range.fixedConsumption);
  const start = +range.start;
  const end = Math.min(+range.end, +now);
  const baselineValue = finiteOrNull(range.baselineValue);
  const samples = readings
    .map(({ date, value }) => ({ time: Date.parse(date), value: finiteOrNull(value) }))
    .filter(({ time, value }) => Number.isFinite(time) && time <= +now && value != null)
    .sort((left, right) => left.time - right.time);

  if (baselineValue != null) {
    const first = samples.findIndex(({ time }) => time >= start);
    samples.splice(0, first === -1 ? samples.length : first);
    if (samples[0]?.time === start) samples.shift();
    samples.unshift({ time: start, value: baselineValue });
  }

  let consumption = 0;
  let coveredTime = 0;
  let estimated = false;
  for (let index = 1; index < samples.length; index += 1) {
    const previous = samples[index - 1];
    const current = samples[index];
    const delta = current.value - previous.value;
    const duration = current.time - previous.time;
    const overlap = Math.min(end, current.time) - Math.max(start, previous.time);
    if (overlap <= 0 || duration <= 0 || delta < 0) continue;
    consumption += delta * overlap / duration;
    coveredTime += overlap;
    estimated ||= overlap < duration;
  }

  return {
    consumption: fixedConsumption == null ? consumption : Math.max(0, fixedConsumption),
    coveredDays: coveredTime / 86400000,
    status: fixedConsumption != null ? "billed" : coveredTime === 0 ? "missing" : estimated ? "estimated" : "measured"
  };
}

function exactCycleContext(preference) {
  if (!preference || typeof preference !== "object") return null;
  const current = normalizeExactRange(preference.exactCurrent || preference.current);
  if (!current) return null;
  const previous = normalizeExactRange(preference.exactPrevious || preference.previous);
  const cycle = normalizeCycle(preference);
  return {
    preference: cycle,
    current,
    previous: previous || previousRangeFromCurrent(current, cycle.start),
    label: formatRange(current.start, current.end),
    exact: true
  };
}

function normalizeExactRange(value) {
  if (!value?.start || !value?.end) return null;
  const start = calendarDate(value.start, false);
  const end = calendarDate(value.end, true);
  if (!start || !end || end < start) return null;
  const range = { start, end };
  const baselineValue = finiteOrNull(value.baselineValue);
  const fixedConsumption = finiteOrNull(value.fixedConsumption);
  if (baselineValue != null) range.baselineValue = baselineValue;
  if (fixedConsumption != null) range.fixedConsumption = fixedConsumption;
  return range;
}

function previousRangeFromCurrent(current, startDay) {
  const end = new Date(current.start.getTime() - 1);
  return { start: occurrenceOnOrBefore(end, startDay), end };
}

function calendarDate(value, endOfDay) {
  if (value instanceof Date) {
    const date = new Date(value);
    if (!Number.isFinite(date.getTime())) return null;
    date.setHours(endOfDay ? 23 : 0, endOfDay ? 59 : 0, endOfDay ? 59 : 0, endOfDay ? 999 : 0);
    return date;
  }
  const text = String(value);
  const match = /^(\d{4})-(\d{2})-(\d{2})/.exec(text);
  if (match) {
    const date = new Date(Number(match[1]), Number(match[2]) - 1, Number(match[3]));
    date.setHours(endOfDay ? 23 : 0, endOfDay ? 59 : 0, endOfDay ? 59 : 0, endOfDay ? 999 : 0);
    return date;
  }
  const date = new Date(value);
  if (!Number.isFinite(date.getTime())) return null;
  date.setHours(endOfDay ? 23 : 0, endOfDay ? 59 : 0, endOfDay ? 59 : 0, endOfDay ? 999 : 0);
  return date;
}

function finiteOrNull(value) {
  if (value == null || value === "") return null;
  const number = Number(value);
  return Number.isFinite(number) ? number : null;
}

function occurrenceOnOrBefore(reference, day) {
  const candidate = cycleDate(reference.getFullYear(), reference.getMonth(), day, false);
  return candidate <= reference ? candidate : cycleDate(reference.getFullYear(), reference.getMonth() - 1, day, false);
}

function occurrenceAfter(reference, day) {
  let candidate = cycleDate(reference.getFullYear(), reference.getMonth(), day, true);
  if (candidate <= reference) candidate = cycleDate(reference.getFullYear(), reference.getMonth() + 1, day, true);
  return candidate;
}

function cycleDate(year, month, day, endOfDay) {
  const lastDay = new Date(year, month + 1, 0).getDate();
  const date = new Date(year, month, Math.min(day, lastDay));
  date.setHours(endOfDay ? 23 : 0, endOfDay ? 59 : 0, endOfDay ? 59 : 0, endOfDay ? 999 : 0);
  return date;
}

function formatRange(start, end) {
  const formatter = new Intl.DateTimeFormat("pt-BR", { day: "2-digit", month: "short" });
  return `${formatter.format(start).replace(".", "")} – ${formatter.format(end).replace(".", "")}`;
}
