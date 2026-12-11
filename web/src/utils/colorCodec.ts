export interface PaletteSwatch {
  name: string;
  hex: string;
  colorArgb: number;
}

export function cssHexToComposeColorLong(hex: string): number {
  const clean = hex.trim().replace(/^#/, '');
  const normalized = clean.length === 8 ? clean.slice(2) : clean.padStart(6, '0').slice(-6);
  const rgb24 = Number.parseInt(normalized, 16) & 0xffffff;
  const argb32 = 0xff000000n | BigInt(rgb24);
  const signed64 = BigInt.asIntN(64, argb32 << 32n);
  return Number(signed64);
}

export function argbLongTo32Bit(colorArgb: number): number {
  if (!Number.isFinite(colorArgb)) return 0xff2b5b4e;
  const big = BigInt(Math.trunc(colorArgb));
  const abs = big < 0n ? -big : big;
  if (abs > 0xffffffffn) {
    return Number(BigInt.asUintN(32, big >> 32n));
  }
  return Number(BigInt.asUintN(32, big));
}

export function argbToCssHex(colorArgb: number): string {
  const u32 = argbLongTo32Bit(colorArgb);
  const rgb = u32 & 0xffffff;
  return `#${rgb.toString(16).toUpperCase().padStart(6, '0')}`;
}

export function argbWithAlpha(colorArgb: number, alpha: number): string {
  const u32 = argbLongTo32Bit(colorArgb);
  const r = (u32 >> 16) & 0xff;
  const g = (u32 >> 8) & 0xff;
  const b = u32 & 0xff;
  const a = Math.max(0, Math.min(1, alpha));
  return `rgba(${r}, ${g}, ${b}, ${a})`;
}

const RAW_TAG_SWATCHES: Array<{ name: string; hex: string }> = [
  { name: 'Sage', hex: '#2B5B4E' },
  { name: 'Terracotta', hex: '#B85A3F' },
  { name: 'Dusk', hex: '#5D5F8D' },
  { name: 'Amber', hex: '#C48B28' },
  { name: 'Teal', hex: '#357A8C' },
  { name: 'Berry', hex: '#9E4B6C' },
  { name: 'Olive', hex: '#5A7D43' },
  { name: 'Walnut', hex: '#7A5C43' },
];

export const TAG_PALETTE: PaletteSwatch[] = RAW_TAG_SWATCHES.map((s) => ({
  name: s.name,
  hex: s.hex,
  colorArgb: cssHexToComposeColorLong(s.hex),
}));

export const DEFAULT_SAGE_COLOR_ARGB = TAG_PALETTE[0].colorArgb;
