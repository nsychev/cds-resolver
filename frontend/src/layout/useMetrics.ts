import { useEffect, useRef, useState } from 'react';

/**
 * Widths of the result line, in `em` of the standings font.
 * They have to match the grid in `index.css`.
 */
export const COLUMNS = {
  rank: 2.9,
  problem: 2.9,
  solved: 2.7,
  penalty: 4.3,
  padding: 1.4,
  /** Smallest gap between the problems and the total, so they never touch. */
  gap: 1.2,
  /** Problem cells grow into the free width up to this much of their base size. */
  problemStretch: 1.4,
};

/** Height of a standings row (team name plus result line) and of the header, in `em`. */
export const ROW_EM = 2.7;
export const HEADER_EM = 1.5;

export interface Metrics {
  font: number
  rowHeight: number
  /** How many rows fit on the screen at the chosen font size. */
  visibleRows: number
  /**
   * Column widths in pixels. They have to be pixels rather than `em`: the header and the rows
   * are two separate grids drawn at different font sizes, and `em` columns would not line up.
   */
  columns: {
    rank: number
    problem: number
    problemMax: number
    solved: number
    penalty: number
    gap: number
    padding: number
  }
}

/**
 * Chooses the font size so that a result line fits the screen width whatever the number of
 * problems is, and so that at least `minRows` rows fit its height. Everything else is derived
 * from it, which is what makes the same build work on a laptop and on an arena screen without
 * touching any CSS.
 */
export function useMetrics(problemCount: number, minRows: number, fontScale: number) {
  const ref = useRef<HTMLDivElement>(null);
  const [metrics, setMetrics] = useState<Metrics>(() => build(24, minRows, 1));

  useEffect(() => {
    const element = ref.current;
    if (!element) return;

    const measure = () => {
      const width = element.clientWidth;
      const height = element.clientHeight;
      if (width === 0 || height === 0) return;

      const line = COLUMNS.padding + COLUMNS.rank + COLUMNS.problem * problemCount
        + COLUMNS.gap + COLUMNS.solved + COLUMNS.penalty;
      const byWidth = width / line;
      const byHeight = height / (HEADER_EM + minRows * ROW_EM);
      const font = Math.max(6, Math.min(byWidth, byHeight) * fontScale);
      // The epsilon matters: when the font is limited by the height, the rows add up to exactly
      // the available space and binary rounding would otherwise drop the last one.
      const rows = Math.max(1, Math.floor((height - font * HEADER_EM) / (font * ROW_EM) + 1e-6));
      setMetrics(build(font, rows, problemCount));
    };

    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    return () => observer.disconnect();
  }, [problemCount, minRows, fontScale]);

  return [ref, metrics] as const;
}

function build(font: number, visibleRows: number, problemCount: number): Metrics {
  const problem = COLUMNS.problem * font;
  return {
    font,
    rowHeight: font * ROW_EM,
    visibleRows,
    columns: {
      rank: COLUMNS.rank * font,
      problem,
      problemMax: problemCount > 0 ? problem * COLUMNS.problemStretch : problem,
      solved: COLUMNS.solved * font,
      penalty: COLUMNS.penalty * font,
      gap: COLUMNS.gap * font,
      padding: COLUMNS.padding * font,
    },
  };
}
