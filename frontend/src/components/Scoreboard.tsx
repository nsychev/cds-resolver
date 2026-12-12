import { useMemo } from 'react';
import { HEADER_EM, ROW_EM, useMetrics } from '../layout/useMetrics';
import { stripe } from '../layout/visual';
import type { Board, VisualConfig } from '../types';
import type { View } from '../resolver/replay';
import { fastTiming, TIMING } from '../resolver/useAnimatedIndex';
import { TeamRow } from './TeamRow';

interface Props {
  board: Board
  view: View
  /** The team currently climbing to a new place, if any. */
  flyingTeam: string | null
  /** True while several steps are played at once, which climbs at a quicker tempo. */
  fast: boolean
  /** The fast-forward tempo, which the climb has to match. */
  speed: number
  /** The standings have jumped rather than been played out; nothing animates. */
  jumped: boolean
  visual: VisualConfig
  minRows: number
  fontScale: number
  /** How many teams are shown above the team being resolved. */
  cursorRow: number
}

/** Position of the team called out last, or -1 before any of them has been. */
function lastCalledOut(announced: ReadonlySet<string>, positions: Record<string, number>): number {
  let last = -1;
  for (const id of announced) last = Math.max(last, positions[id] ?? -1);
  return last;
}

/**
 * Which row the viewport starts at.
 */
function scrollTop(
  view: View,
  visibleRows: number,
  maxTop: number,
  cursorRow: number,
  positions: Record<string, number>,
): number {
  const clamp = (row: number) => Math.min(Math.max(row, 0), maxTop);
  if (view.phase === 'resolving') return clamp(view.cursor - cursorRow);
  if (view.phase === 'announcing') {
    // After all qualified teams were announced, stop at the last one.
    const anchor = view.cursor >= 0 ? view.cursor : lastCalledOut(view.announced, positions);
    if (anchor < 0) return 0;
    const below = Math.min(cursorRow, visibleRows - 1);
    return clamp(anchor - (visibleRows - 1 - below));
  }
  // The frozen standings and the standings right after the resolving are read from the top.
  return 0;
}

export function Scoreboard(props: Props) {
  const { board, view, flyingTeam, fast, speed, jumped, visual, minRows, fontScale, cursorRow } = props;
  const problems = board.contest.problems;
  const [containerRef, metrics] = useMetrics(problems.length, minRows, fontScale);

  const teams = useMemo(
    () => Object.fromEntries(board.contest.teams.map(team => [team.id, team])),
    [board],
  );
  // Don't reorder rows in DOM: this stops animations.
  const positions = useMemo(
    () => Object.fromEntries(view.order.map((id, index) => [id, index])),
    [view.order],
  );
  const medals = useMemo(() => {
    const names = Object.keys(visual.medals);
    const result: Record<string, string> = {};
    for (const team of board.contest.teams) {
      const medal = names.find(name => team.awards.some(award => award.toLowerCase().includes(name)));
      if (medal) result[team.id] = medal;
    }
    return result;
  }, [board, visual.medals]);

  const maxTop = Math.max(0, view.order.length - metrics.visibleRows);
  const top = scrollTop(view, metrics.visibleRows, maxTop, cursorRow, positions);
  const final = view.phase === 'done' || view.phase === 'announcing';

  const style = {
    '--font': `${metrics.font}px`,
    '--row-h': `${metrics.rowHeight}px`,
    '--viewport-h': `${metrics.visibleRows * metrics.rowHeight}px`,
    '--header-em': HEADER_EM,
    '--row-em': ROW_EM,
    '--c-rank': `${metrics.columns.rank}px`,
    '--c-solved': `${metrics.columns.solved}px`,
    '--c-penalty': `${metrics.columns.penalty}px`,
    '--c-prob': `${metrics.columns.problem}px`,
    '--c-prob-max': `${metrics.columns.problemMax}px`,
    '--c-gap': `${metrics.columns.gap}px`,
    '--c-pad': `${metrics.columns.padding / 2}px`,
    '--n-prob': problems.length,
    '--header-scale': visual.headerScale,
    '--name-scale': visual.teamNameScale,
    '--results-scale': visual.resultsScale,
    '--move-ms': jumped ? '0ms' : `${fast || final ? fastTiming(speed).move : TIMING.move}ms`,
  } as React.CSSProperties;

  // When team is climbing up, it holds the highlight.
  const currentTeam = flyingTeam ?? (view.cursor >= 0 ? view.order[view.cursor] : null);

  return (
    <div className="board" ref={containerRef} style={style}>
      <div className="header">
        <div className="header__line">
          <div className="header__rank">#</div>
          {problems.map(problem => (
            <div
              className="header__problem"
              key={problem.id}
              title={problem.name}
              style={problem.color ? { borderBottomColor: problem.color } : undefined}
            >
              {problem.letter}
            </div>
          ))}
          <div />
          <div className="header__solved">=</div>
          <div className="header__penalty">time</div>
        </div>
      </div>

      <div className="viewport">
        <div className="rows" style={{ transform: `translateY(${-top * metrics.rowHeight}px)` }}>
          {board.order.map((id) => {
            const team = teams[id];
            const row = view.rows[id];
            const position = positions[id];
            if (!team || !row || position === undefined) return null;
            // When team climbs out of the screen, put it straight away in its real place.
            const flying = id === flyingTeam;
            const placed = flying ? Math.max(position, top - 1) : position;
            return (
              <TeamRow
                key={id}
                team={team}
                row={row}
                rank={view.ranks[position]}
                position={placed}
                rowHeight={metrics.rowHeight}
                current={id === currentTeam}
                armed={view.armed?.team === id ? view.armed.problem : -1}
                flying={flying}
                revealed={view.revealed?.team === id ? view.revealed.problem : -1}
                announced={view.announced.has(id)}
                background={stripe(visual.rowStripes, row.solved, position)}
                medal={final ? medals[id] ?? null : null}
              />
            );
          })}
        </div>
      </div>
    </div>
  );
}
