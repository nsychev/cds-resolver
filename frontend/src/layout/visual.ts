import type { VisualConfig } from '../types';

export const DEFAULT_VISUAL: VisualConfig = {
  fontFamily: '\'Helvetica Neue\', Helvetica, Arial, sans-serif',
  css: [],
  fontScale: 1,
  rows: 9,
  cursorRow: 3,
  headerScale: 0.72,
  teamNameScale: 0.95,
  resultsScale: 0.85,
  teamNameWeight: 700,
  problemsWeight: 700,
  background: '#05070d',
  awardBackground: null,
  text: '#ffffff',
  mutedText: '#8794ad',
  line: '#1c2437',
  rowStripes: ['#090d16', '#141b2b', '#07151e', '#112530'],
  currentRow: '#33275c',
  qualifiedRow: '#0f4a2a',
  cells: {
    solved: '#1f8f4d',
    firstToSolve: '#0fae7a',
    rejected: '#7d2a2a',
    pending: '#d98018',
    notAttempted: 'rgba(255, 255, 255, 0.06)',
  },
  medals: { gold: '#f2c74c', silver: '#c8cdd4', bronze: '#cd8c4a' },
  awardTemplate: null,
};

/**
 * Lays whatever the server sent over the built-in look.
 *
 * The two sides are versioned apart: a resolver updated while a screen still has the old page open,
 * or the other way round, will send a config that is missing a field this build reads. Taking the
 * payload as it comes would then crash the render and leave a black screen in a hall, so every
 * field falls back to the built-in value and the screen keeps working.
 */
export function mergeVisual(config: Partial<VisualConfig> | null | undefined): VisualConfig {
  return {
    ...DEFAULT_VISUAL,
    ...(config ?? {}),
    cells: { ...DEFAULT_VISUAL.cells, ...(config?.cells ?? {}) },
    medals: { ...DEFAULT_VISUAL.medals, ...(config?.medals ?? {}) },
    css: config?.css ?? DEFAULT_VISUAL.css,
    rowStripes: config?.rowStripes ?? DEFAULT_VISUAL.rowStripes,
  };
}

/**
 * Picks black or white text for a background, so a config only has to name one color per cell
 * state and the mark on top of it stays readable.
 */
export function readableOn(color: string): string {
  const hex = /^#([0-9a-f]{3}|[0-9a-f]{6})$/i.exec(color.trim());
  if (!hex) return '#ffffff';
  const digits = hex[1].length === 3
    ? hex[1].split('').map(c => c + c).join('')
    : hex[1];
  const channel = (from: number) => {
    const value = parseInt(digits.slice(from, from + 2), 16) / 255;
    return value <= 0.04045 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4;
  };
  const luminance = 0.2126 * channel(0) + 0.7152 * channel(2) + 0.0722 * channel(4);
  return luminance > 0.36 ? '#10131a' : '#ffffff';
}

/**
 * Background of a row: the first index groups teams by how many problems they have solved, the
 * second alternates inside that group. A config may give one, two or four colors.
 */
export function stripe(stripes: string[], solved: number, position: number): string {
  if (stripes.length >= 4) return stripes[(solved % 2) * 2 + (position % 2)];
  if (stripes.length === 2) return stripes[solved % 2];
  return stripes[0] ?? DEFAULT_VISUAL.rowStripes[0];
}

/** The custom properties `index.css` is written against. */
export function cssVariables(visual: VisualConfig): Record<string, string> {
  const cells = visual.cells;
  return {
    '--font-family': visual.fontFamily,
    '--name-weight': String(visual.teamNameWeight),
    '--problems-weight': String(visual.problemsWeight),
    '--bg': visual.background,
    '--award-bg': visual.awardBackground ?? visual.background,
    '--fg': visual.text,
    '--muted': visual.mutedText,
    '--line': visual.line,
    '--current': visual.currentRow,
    '--current-fg': readableOn(visual.currentRow),
    '--qualified': visual.qualifiedRow,
    '--qualified-fg': readableOn(visual.qualifiedRow),
    '--solved': cells.solved,
    '--solved-fg': readableOn(cells.solved),
    '--fts': cells.firstToSolve,
    '--fts-fg': readableOn(cells.firstToSolve),
    '--failed': cells.rejected,
    '--failed-fg': readableOn(cells.rejected),
    '--pending': cells.pending,
    '--pending-fg': readableOn(cells.pending),
    '--empty': cells.notAttempted,
    '--gold': visual.medals.gold ?? DEFAULT_VISUAL.medals.gold,
    '--silver': visual.medals.silver ?? DEFAULT_VISUAL.medals.silver,
    '--bronze': visual.medals.bronze ?? DEFAULT_VISUAL.medals.bronze,
  };
}
