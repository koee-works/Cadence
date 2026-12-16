/**
 * A file from public/, under the app's base path. The web build is served from a subfolder
 * on GitHub Pages (/Cadence/), so a root path like "/art.jpg" would 404 there.
 */
export function assetUrl(file: string): string {
  const env = (import.meta as unknown as { env?: { BASE_URL?: string } }).env;
  const base = env?.BASE_URL ?? '/';
  return `${base.endsWith('/') ? base : `${base}/`}${file.replace(/^\//, '')}`;
}
