import type { Board, Row, Step } from '../types';

export type Phase = 'frozen' | 'resolving' | 'done' | 'announcing';

export interface View {
  phase: Phase
  /** Team ids, best first. */
  order: string[]
  /** Rank of `order[i]`. */
  ranks: number[]
  rows: Record<string, Row>
  /** Position of the current team, or -1. */
  cursor: number
  /** Qualified teams that were already announced. */
  announced: ReadonlySet<string>
  /** The award screen to show instead of the standings. */
  award: { team: string, awards: string[] } | null
  /** The cell that is blinking, waiting for the presenter to commit to it. */
  armed: { team: string, problem: number } | null
  /** The cell the last step has just revealed. */
  revealed: { team: string, problem: number, accepted: boolean } | null
}

const NOBODY: ReadonlySet<string> = new Set();

function calledOut(board: Board, order: string[], cursor: number): ReadonlySet<string> {
  const qualified = new Set(board.contest.teams.filter(team => team.qualified).map(team => team.id));
  const until = cursor < 0 ? order.length : cursor;
  return new Set(order.slice(0, until).filter(id => qualified.has(id)));
}

export interface ReplayOptions {
  /**
   * Show the result of the last step but leave the team where it was. The move is a beat of its
   * own: the audience reads the `+` first, and only then the row sets off.
   */
  holdMove?: boolean
}

/**
 * Builds the state of the standings after `index` steps.
 *
 * Replaying from the beginning every time keeps this a pure function of (plan, index), which is
 * what makes stepping backwards and jumping around free of accumulated drift. A contest with a few
 * hundred teams needs well under a millisecond per call.
 */
export function replay(board: Board, steps: Step[], index: number, options: ReplayOptions = {}): View {
  const order = [...board.order];
  const ranks = [...board.ranks];
  const rows: Record<string, Row> = { ...board.rows };
  let cursor = -1;
  let phase: Phase = 'frozen';
  let award: View['award'] = null;
  let armed: View['armed'] = null;
  let revealed: View['revealed'] = null;
  let announced: View['announced'] = NOBODY;

  const limit = Math.min(index, steps.length);
  for (let i = 0; i < limit; i++) {
    const step = steps[i];
    // Only the last step contributes a transient highlight.
    const last = i === limit - 1;
    award = null;
    revealed = null;
    switch (step.type) {
      case 'start':
        cursor = step.cursor;
        phase = 'resolving';
        armed = null;
        break;
      case 'cursorUp':
        cursor = step.cursor;
        armed = null;
        break;
      case 'focus':
        armed = { team: step.team, problem: step.problem };
        break;
      case 'reveal': {
        armed = null;
        rows[step.team] = step.row;
        const hold = last && options.holdMove === true && step.to !== step.from;
        if (hold) {
          // The move is a beat of its own: the result is read first, then the row sets off.
        } else if (step.order && step.ranks) {
          order.splice(0, order.length, ...step.order);
          ranks.splice(0, ranks.length, ...step.ranks);
        } else {
          order.splice(step.to, 0, ...order.splice(step.from, 1));
          ranks.splice(step.to, 0, ...ranks.splice(step.from, 1));
          for (const [position, rank] of Object.entries(step.rankPatch)) {
            ranks[Number(position)] = rank;
          }
        }
        if (last) {
          revealed = { team: step.team, problem: step.problem, accepted: step.accepted };
        }
        break;
      }
      case 'award':
        armed = null;
        if (last) {
          award = { team: step.team, awards: step.awards };
        }
        break;
      case 'announce':
        cursor = step.cursor;
        armed = null;
        phase = 'announcing';
        announced = calledOut(board, order, step.cursor);
        break;
      case 'finish':
        cursor = -1;
        armed = null;
        phase = 'done';
        break;
    }
  }

  return { phase, order, ranks, rows, cursor, announced, award, armed, revealed };
}
