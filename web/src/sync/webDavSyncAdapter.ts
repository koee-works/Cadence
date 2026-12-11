import { decodeBackupJson, encodeBackupJson } from './backupJsonCodec';
import { CadenceSyncSnapshot, DavConnectionConfig } from './syncTypes';

export interface WebDavPullResult {
  snapshot: CadenceSyncSnapshot | null;
  etag: string | null;
}

function validateAndNormalizeBaseUrl(config: DavConnectionConfig): string {
  const raw = config.serverUrl.trim().replace(/\/+$/, '');
  if (!raw) throw new Error('WebDAV server URL is required.');
  if (/^http:\/\//i.test(raw)) {
    if (!config.allowInsecureHttp) {
      throw new Error(
        "HTTPS is required by default. Enable 'Allow local HTTP' in server settings for LAN testing.",
      );
    }
  } else if (!/^https:\/\//i.test(raw)) {
    throw new Error('Server URL must start with https://');
  }
  return raw;
}

function normalizeRemotePath(remotePath: string): string {
  const cleaned = remotePath.trim() || '/cadence/cadence-sync.json';
  return cleaned.startsWith('/') ? cleaned : `/${cleaned}`;
}

function buildHeaders(config: DavConnectionConfig, extra: Record<string, string> = {}): HeadersInit {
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

function wrapFetchError(err: unknown, contextUrl: string): Error {
  if (err instanceof TypeError) {
    return new Error(
      `Browser could not reach ${contextUrl}. Ensure HTTPS/CORS allows web requests from this origin (Nextcloud/WebDAV servers require Access-Control-Allow-Origin and PROPFIND/GET/PUT/MKCOL headers).`,
    );
  }
  return err instanceof Error ? err : new Error(String(err));
}

export async function testWebDavConnection(config: DavConnectionConfig): Promise<string> {
  const baseUrl = validateAndNormalizeBaseUrl(config);
  const propfindBody = `<?xml version="1.0" encoding="utf-8" ?>\n<d:propfind xmlns:d="DAV:">\n  <d:prop><d:resourcetype/></d:prop>\n</d:propfind>`;

  try {
    const resp = await fetch(baseUrl, {
      method: 'PROPFIND',
      headers: buildHeaders(config, {
        Depth: '0',
        Accept: 'application/xml, text/xml',
        'Content-Type': 'application/xml; charset=utf-8',
      }),
      body: propfindBody,
    });
    if ([200, 204, 207].includes(resp.status)) {
      return `Connected to WebDAV server (${resp.status})`;
    }
    if (resp.status === 401 || resp.status === 403) {
      throw new Error(`Authentication failed (${resp.status}). Check username & app password.`);
    }
    if (resp.status === 405) {
      const optResp = await fetch(baseUrl, {
        method: 'OPTIONS',
        headers: buildHeaders(config),
      });
      if (optResp.ok) return 'Connected to WebDAV server';
      throw new Error(`Server rejected WebDAV check (${optResp.status})`);
    }
    throw new Error(`Unexpected WebDAV status ${resp.status}: ${resp.statusText}`);
  } catch (err) {
    throw wrapFetchError(err, baseUrl);
  }
}

export async function pullWebDavSnapshot(config: DavConnectionConfig): Promise<WebDavPullResult> {
  const baseUrl = validateAndNormalizeBaseUrl(config);
  const relPath = normalizeRemotePath(config.webDavRemotePath);
  const fileUrl = `${baseUrl}${relPath}`;

  try {
    const resp = await fetch(fileUrl, {
      method: 'GET',
      headers: buildHeaders(config, { Accept: 'application/json' }),
    });
    if (resp.status === 404) {
      return { snapshot: null, etag: null };
    }
    if (resp.status === 401 || resp.status === 403) {
      throw new Error(`WebDAV auth error (${resp.status})`);
    }
    if (!resp.ok) {
      throw new Error(`WebDAV pull failed (${resp.status} ${resp.statusText})`);
    }
    const text = await resp.text();
    const etag = resp.headers.get('ETag');
    if (!text.trim()) {
      return { snapshot: null, etag };
    }
    return {
      snapshot: decodeBackupJson(text),
      etag,
    };
  } catch (err) {
    throw wrapFetchError(err, fileUrl);
  }
}

async function ensureParentDirectories(
  baseUrl: string,
  remoteFilePath: string,
  config: DavConnectionConfig,
): Promise<void> {
  const segments = remoteFilePath
    .replace(/^\/+/, '')
    .split('/')
    .filter(Boolean);
  if (segments.length <= 1) return;
  let cumulative = baseUrl;
  for (let i = 0; i < segments.length - 1; i++) {
    cumulative = `${cumulative}/${segments[i]}`;
    try {
      await fetch(`${cumulative}/`, {
        method: 'MKCOL',
        headers: buildHeaders(config),
      });
    } catch {
      // Ignore if directory already exists or MKCOL is disallowed
    }
  }
}

export async function pushWebDavSnapshot(
  config: DavConnectionConfig,
  snapshot: CadenceSyncSnapshot,
): Promise<string | null> {
  const baseUrl = validateAndNormalizeBaseUrl(config);
  const cleanRelPath = normalizeRemotePath(config.webDavRemotePath);
  await ensureParentDirectories(baseUrl, cleanRelPath, config);

  const fileUrl = `${baseUrl}${cleanRelPath}`;
  const body = encodeBackupJson(snapshot, false);

  try {
    const resp = await fetch(fileUrl, {
      method: 'PUT',
      headers: buildHeaders(config, {
        'Content-Type': 'application/json; charset=utf-8',
      }),
      body,
    });
    if (resp.ok || resp.status === 201 || resp.status === 204) {
      return resp.headers.get('ETag');
    }
    if (resp.status === 401 || resp.status === 403) {
      throw new Error(`WebDAV write unauthorized (${resp.status})`);
    }
    throw new Error(`WebDAV upload failed (${resp.status} ${resp.statusText})`);
  } catch (err) {
    throw wrapFetchError(err, fileUrl);
  }
}
