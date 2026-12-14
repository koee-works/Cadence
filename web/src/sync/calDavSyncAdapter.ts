import { SetTimesConfig, sanitizeSetTimes } from '../engine/setTimesSchedule';
import { AlertQuality, Routine, ScheduleRuleType, SyncTombstone, Tag } from '../models/types';
import { DavConnectionConfig } from './syncTypes';

export interface CalDavTodoItem {
  href: string | null;
  syncUuid: string;
  summary: string;
  description: string;
  status: string;
  dueAtMillis: number | null;
  completedAtMillis: number | null;
  lastModifiedMillis: number;
  categories: string[];
  profileName: string | null;
  ruleType: ScheduleRuleType | null;
  setTimes: SetTimesConfig | null;
  intervalMinutes: number | null;
  colorArgb: number | null;
  iconKey: string | null;
  alertQuality: AlertQuality | null;
  isActive: boolean | null;
}

const VALID_RULES: ScheduleRuleType[] = [
  'AFTER_COMPLETION',
  'DAILY_LOOP',
  'AFTER_DEPENDENCY',
  'MANUAL_ONLY',
  'SET_TIMES',
];

const VALID_ALERTS: AlertQuality[] = [
  'SILENT_NOTIFICATION',
  'STANDARD_NOTIFICATION',
  'ALARM',
];

function pad2(n: number): string {
  return String(Math.floor(n)).padStart(2, '0');
}

export function formatUtcMillis(millis: number): string {
  const d = new Date(millis);
  return `${d.getUTCFullYear()}${pad2(d.getUTCMonth() + 1)}${pad2(d.getUTCDate())}T${pad2(d.getUTCHours())}${pad2(d.getUTCMinutes())}${pad2(d.getUTCSeconds())}Z`;
}

export function parseUtcTimestamp(raw: string | undefined | null): number | null {
  const value = raw?.trim();
  if (!value) return null;
  const match = value.match(
    /^(\d{4})(\d{2})(\d{2})(?:T(\d{2})(\d{2})(\d{2})(Z)?)?$/,
  );
  if (!match) return null;
  const year = Number(match[1]);
  const month = Number(match[2]) - 1;
  const day = Number(match[3]);
  const hour = match[4] ? Number(match[4]) : 0;
  const min = match[5] ? Number(match[5]) : 0;
  const sec = match[6] ? Number(match[6]) : 0;
  const isUtc = match[7] === 'Z';
  if (isUtc) {
    return Date.UTC(year, month, day, hour, min, sec);
  }
  return new Date(year, month, day, hour, min, sec).getTime();
}

function escapeText(input: string): string {
  return input
    .replace(/\\/g, '\\\\')
    .replace(/\n/g, '\\n')
    .replace(/,/g, '\\,')
    .replace(/;/g, '\\;');
}

function unescapeText(input: string): string {
  return input
    .replace(/\\n/g, '\n')
    .replace(/\\N/g, '\n')
    .replace(/\\,/g, ',')
    .replace(/\\;/g, ';')
    .replace(/\\\\/g, '\\');
}

function unfoldLines(raw: string): string[] {
  const normalized = raw.replace(/\r\n/g, '\n').replace(/\r/g, '\n');
  const lines: string[] = [];
  for (const line of normalized.split('\n')) {
    if ((line.startsWith(' ') || line.startsWith('\t')) && lines.length > 0) {
      lines[lines.length - 1] += line.slice(1);
    } else if (line.length > 0) {
      lines.push(line);
    }
  }
  return lines;
}

export function encodeVTodo(
  routine: Routine,
  tags: Tag[],
  profileName: string,
  nowMillis = Date.now(),
): string {
  let status = 'NEEDS-ACTION';
  if (!routine.isActive) {
    status = 'CANCELLED';
  } else if (routine.nextDueAtMillis == null && routine.lastLoggedAtMillis != null) {
    status = 'COMPLETED';
  }
  const effectiveDue = routine.snoozedUntilMillis ?? routine.nextDueAtMillis;
  const dtStamp = formatUtcMillis(nowMillis);
  const lastModified = formatUtcMillis(
    Math.max(routine.updatedAtMillis, routine.createdAtMillis),
  );
  const categories = tags.map((t) => escapeText(t.name)).join(',');

  const lines: string[] = [
    'BEGIN:VCALENDAR',
    'VERSION:2.0',
    'PRODID:-//Cadence//Routine Tracker//EN',
    'BEGIN:VTODO',
    `UID:${routine.syncUuid}@cadence.app`,
    `DTSTAMP:${dtStamp}`,
    `LAST-MODIFIED:${lastModified}`,
    `SUMMARY:${escapeText(routine.name)}`,
  ];
  if (routine.notes.trim()) {
    lines.push(`DESCRIPTION:${escapeText(routine.notes)}`);
  }
  if (effectiveDue != null) {
    lines.push(`DUE:${formatUtcMillis(effectiveDue)}`);
  }
  if (routine.lastLoggedAtMillis != null) {
    lines.push(`COMPLETED:${formatUtcMillis(routine.lastLoggedAtMillis)}`);
  }
  lines.push(`STATUS:${status}`);
  if (categories) {
    lines.push(`CATEGORIES:${categories}`);
  }
  lines.push(`X-CADENCE-SYNC-UUID:${routine.syncUuid}`);
  lines.push(`X-CADENCE-PROFILE-NAME:${escapeText(profileName)}`);
  lines.push(`X-CADENCE-RULE:${routine.ruleType}`);
  if (routine.ruleType === 'SET_TIMES' && routine.setTimes) {
    lines.push(`X-CADENCE-SET-TIMES:${escapeText(JSON.stringify(routine.setTimes))}`);
  }
  lines.push(`X-CADENCE-INTERVAL:${routine.intervalMinutes}`);
  lines.push(`X-CADENCE-ICON:${routine.iconKey}`);
  lines.push(`X-CADENCE-COLOR:${routine.colorArgb}`);
  lines.push(`X-CADENCE-ALERT:${routine.alertQuality}`);
  lines.push(`X-CADENCE-ACTIVE:${routine.isActive}`);
  lines.push('END:VTODO');
  lines.push('END:VCALENDAR');
  return `${lines.join('\r\n')}\r\n`;
}

function buildTodoItem(props: Record<string, string>, href: string | null): CalDavTodoItem | null {
  const rawUid =
    props['X-CADENCE-SYNC-UUID'] ??
    props['UID']?.split('@cadence.app')[0];
  if (!rawUid) return null;
  const syncUuid = rawUid.trim().replace(/[^a-zA-Z0-9_-]/g, '_');
  if (!syncUuid) return null;

  const summaryRaw = props['SUMMARY'];
  if (!summaryRaw) return null;
  const summary = unescapeText(summaryRaw).trim();
  if (!summary) return null;

  const description = unescapeText(props['DESCRIPTION'] ?? '');
  const status = (props['STATUS'] ?? 'NEEDS-ACTION').trim().toUpperCase();
  const dueAtMillis = parseUtcTimestamp(props['DUE']);
  const completedAtMillis = parseUtcTimestamp(props['COMPLETED']);
  const lastModifiedMillis =
    parseUtcTimestamp(props['LAST-MODIFIED']) ??
    parseUtcTimestamp(props['DTSTAMP']) ??
    0;
  const categories = (props['CATEGORIES'] ?? '')
    .split(',')
    .map((s) => unescapeText(s).trim())
    .filter(Boolean);

  const rawRule = props['X-CADENCE-RULE']?.trim() as ScheduleRuleType | undefined;
  let setTimes: SetTimesConfig | null = null;
  try {
    const raw = props['X-CADENCE-SET-TIMES'];
    setTimes = raw ? sanitizeSetTimes(JSON.parse(unescapeText(raw))) : null;
  } catch {
    setTimes = null;
  }
  // A rule we can't run without its schedule falls back to On-Demand.
  const ruleType =
    rawRule === 'SET_TIMES' && !setTimes
      ? 'MANUAL_ONLY'
      : rawRule && VALID_RULES.includes(rawRule)
        ? rawRule
        : null;

  const rawAlert = props['X-CADENCE-ALERT']?.trim() as AlertQuality | undefined;
  const alertQuality = rawAlert && VALID_ALERTS.includes(rawAlert) ? rawAlert : null;

  const intervalRaw = props['X-CADENCE-INTERVAL']?.trim();
  const intervalMinutes = intervalRaw && /^\d+$/.test(intervalRaw) ? Number(intervalRaw) : null;

  const colorRaw = props['X-CADENCE-COLOR']?.trim();
  const colorArgb = colorRaw && /^-?\d+$/.test(colorRaw) ? Number(colorRaw) : null;

  const activeRaw = props['X-CADENCE-ACTIVE']?.trim().toLowerCase();
  const isActive = activeRaw === 'true' ? true : activeRaw === 'false' ? false : null;

  return {
    href,
    syncUuid,
    summary,
    description,
    status,
    dueAtMillis,
    completedAtMillis,
    lastModifiedMillis,
    categories,
    profileName: props['X-CADENCE-PROFILE-NAME']
      ? unescapeText(props['X-CADENCE-PROFILE-NAME']).trim() || null
      : null,
    ruleType,
    setTimes,
    intervalMinutes,
    colorArgb,
    iconKey: props['X-CADENCE-ICON']?.trim() || null,
    alertQuality,
    isActive,
  };
}

export function parseVTodos(icsContent: string, href: string | null = null): CalDavTodoItem[] {
  const lines = unfoldLines(icsContent);
  const results: CalDavTodoItem[] = [];
  let inTodo = false;
  let props: Record<string, string> = {};

  for (const line of lines) {
    const trimmed = line.trim();
    if (trimmed.toUpperCase() === 'BEGIN:VTODO') {
      inTodo = true;
      props = {};
      continue;
    }
    if (trimmed.toUpperCase() === 'END:VTODO') {
      if (inTodo) {
        const item = buildTodoItem(props, href);
        if (item) results.push(item);
      }
      inTodo = false;
      props = {};
      continue;
    }
    if (!inTodo) continue;
    const colonIdx = line.indexOf(':');
    if (colonIdx <= 0) continue;
    const rawName = line.slice(0, colonIdx);
    const key = rawName.split(';')[0].toUpperCase();
    const value = line.slice(colonIdx + 1);
    props[key] = value;
  }

  return results;
}

function resolveCollectionUrl(config: DavConnectionConfig): string {
  const target = (config.calDavCollectionUrl.trim() || config.serverUrl.trim()).replace(/\/+$/, '');
  if (!target) throw new Error('CalDAV collection URL is required.');
  if (/^http:\/\//i.test(target)) {
    if (!config.allowInsecureHttp) {
      throw new Error(
        "HTTPS is required by default. Enable 'Allow local HTTP' in server settings for LAN testing.",
      );
    }
  } else if (!/^https:\/\//i.test(target)) {
    throw new Error('CalDAV URL must start with https://');
  }
  return target;
}

function buildAuthHeaders(config: DavConnectionConfig, extra: Record<string, string> = {}): HeadersInit {
  const headers: Record<string, string> = { ...extra };
  if (config.username || config.password) {
    const raw = `${config.username}:${config.password}`;
    const bytes = new TextEncoder().encode(raw);
    let binary = '';
    bytes.forEach((b) => {
      binary += String.fromCharCode(b);
    });
    headers.Authorization = `Basic ${btoa(binary)}`;
  }
  return headers;
}

function decodeXmlEntities(raw: string): string {
  return raw
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&amp;/g, '&')
    .replace(/&quot;/g, '"')
    .replace(/&apos;/g, "'")
    .replace(/&#13;/g, '\r')
    .replace(/&#10;/g, '\n');
}

function extractCalendarDataBlocks(xml: string): Array<{ href: string | null; ics: string }> {
  const responseRegex = /<(?:[a-zA-Z0-9_]+:)?response\b[^>]*>([\s\S]*?)<\/(?:[a-zA-Z0-9_]+:)?response>/gi;
  const hrefRegex = /<(?:[a-zA-Z0-9_]+:)?href\b[^>]*>([\s\S]*?)<\/(?:[a-zA-Z0-9_]+:)?href>/i;
  const calDataRegex =
    /<(?:[a-zA-Z0-9_]+:)?calendar-data\b[^>]*>([\s\S]*?)<\/(?:[a-zA-Z0-9_]+:)?calendar-data>/gi;

  const list: Array<{ href: string | null; ics: string }> = [];
  const responses = Array.from(xml.matchAll(responseRegex));
  if (responses.length === 0) {
    for (const m of xml.matchAll(calDataRegex)) {
      list.push({ href: null, ics: decodeXmlEntities(m[1]) });
    }
    return list;
  }

  for (const match of responses) {
    const block = match[1];
    const hrefMatch = block.match(hrefRegex);
    const calMatch = block.match(
      /<(?:[a-zA-Z0-9_]+:)?calendar-data\b[^>]*>([\s\S]*?)<\/(?:[a-zA-Z0-9_]+:)?calendar-data>/i,
    );
    if (calMatch?.[1]) {
      list.push({
        href: hrefMatch?.[1]?.trim() ?? null,
        ics: decodeXmlEntities(calMatch[1]),
      });
    }
  }
  return list;
}

function wrapCalDavError(err: unknown, url: string): Error {
  if (err instanceof TypeError) {
    return new Error(
      `Browser could not reach ${url}. Ensure HTTPS and CORS headers allow CalDAV methods (PROPFIND, REPORT, PUT, DELETE) from this origin.`,
    );
  }
  return err instanceof Error ? err : new Error(String(err));
}

export async function testCalDavConnection(config: DavConnectionConfig): Promise<string> {
  const targetUrl = resolveCollectionUrl(config);
  const body = `<?xml version="1.0" encoding="utf-8" ?>\n<d:propfind xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav">\n  <d:prop>\n    <d:resourcetype/>\n    <d:displayname/>\n  </d:prop>\n</d:propfind>`;

  try {
    const resp = await fetch(targetUrl, {
      method: 'PROPFIND',
      headers: buildAuthHeaders(config, {
        Depth: '0',
        'Content-Type': 'application/xml; charset=utf-8',
      }),
      body,
    });
    if (resp.status === 200 || resp.status === 207) {
      return `Connected to CalDAV server (${resp.status})`;
    }
    if (resp.status === 401 || resp.status === 403) {
      throw new Error(`CalDAV authentication failed (${resp.status})`);
    }
    throw new Error(`CalDAV server returned ${resp.status}: ${resp.statusText}`);
  } catch (err) {
    throw wrapCalDavError(err, targetUrl);
  }
}

export async function pullCalDavVtodos(config: DavConnectionConfig): Promise<CalDavTodoItem[]> {
  const collectionUrl = resolveCollectionUrl(config);
  const reportXml = `<?xml version="1.0" encoding="utf-8" ?>\n<c:calendar-query xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav">\n  <d:prop>\n    <d:getetag/>\n    <c:calendar-data/>\n  </d:prop>\n  <c:filter>\n    <c:comp-filter name="VCALENDAR">\n      <c:comp-filter name="VTODO"/>\n    </c:comp-filter>\n  </c:filter>\n</c:calendar-query>`;

  try {
    const resp = await fetch(collectionUrl, {
      method: 'REPORT',
      headers: buildAuthHeaders(config, {
        Depth: '1',
        'Content-Type': 'application/xml; charset=utf-8',
      }),
      body: reportXml,
    });
    if (resp.status === 404) return [];
    if (resp.status === 401 || resp.status === 403) {
      throw new Error(`CalDAV auth failed (${resp.status})`);
    }
    if (resp.status !== 200 && resp.status !== 207) {
      throw new Error(`CalDAV REPORT failed (${resp.status} ${resp.statusText})`);
    }
    const xml = await resp.text();
    const blocks = extractCalendarDataBlocks(xml);
    return blocks.flatMap((b) => parseVTodos(b.ics, b.href));
  } catch (err) {
    throw wrapCalDavError(err, collectionUrl);
  }
}

export async function pushCalDavRoutines(
  config: DavConnectionConfig,
  routinesWithTags: Array<{ routine: Routine; tags: Tag[] }>,
  profileNamesById: Map<number, string>,
  tombstones: SyncTombstone[],
): Promise<number> {
  const collectionUrl = resolveCollectionUrl(config);
  let pushed = 0;

  try {
    for (const item of routinesWithTags) {
      const r = item.routine;
      const profileName = profileNamesById.get(r.profileId) ?? 'Personal';
      const ics = encodeVTodo(r, item.tags, profileName);
      const targetUrl = `${collectionUrl}/${r.syncUuid}.ics`;
      const resp = await fetch(targetUrl, {
        method: 'PUT',
        headers: buildAuthHeaders(config, {
          'Content-Type': 'text/calendar; charset=utf-8',
        }),
        body: ics,
      });
      if (!resp.ok && ![200, 201, 204].includes(resp.status)) {
        throw new Error(`Failed uploading ${r.name} (${resp.status} ${resp.statusText})`);
      }
      pushed++;
    }

    for (const tomb of tombstones.filter((t) => t.entityType === 'ROUTINE')) {
      try {
        await fetch(`${collectionUrl}/${tomb.syncUuid}.ics`, {
          method: 'DELETE',
          headers: buildAuthHeaders(config),
        });
      } catch {
        // Ignore missing VTODO deletions
      }
    }
    return pushed;
  } catch (err) {
    throw wrapCalDavError(err, collectionUrl);
  }
}
