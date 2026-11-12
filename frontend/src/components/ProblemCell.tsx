import { memo } from 'react';
import type { Cell } from '../types';

interface Props {
  cell: Cell
  /** The cell is animating before revealing. */
  armed: boolean
  /** The cell has just been revealed. */
  revealed: boolean
}

function state(cell: Cell): string {
  if (cell.solved) return cell.firstToSolve ? 'fts' : 'solved';
  if (cell.pending > 0) return 'pending';
  if (cell.attempts > 0) return 'failed';
  return 'empty';
}

/**
 * `+` / `+2` for a solved problem, `-3` for a failed one and `?2` while the result is hidden,
 * where the number is always how many attempts the team has spent on the problem.
 */
function mark(cell: Cell): string {
  if (cell.solved) return cell.attempts > 0 ? `+${cell.attempts}` : '+';
  if (cell.pending > 0) return `?${cell.attempts + cell.pending}`;
  if (cell.attempts > 0) return `−${cell.attempts}`;
  return '';
}

export const ProblemCell = memo(function ProblemCell({ cell, armed, revealed }: Props) {
  const classes = ['cell', `cell--${state(cell)}`];
  if (armed) classes.push('cell--armed');
  if (revealed) classes.push(cell.solved ? 'cell--just-solved' : 'cell--just-failed');

  return <div className={classes.join(' ')}>{mark(cell)}</div>;
});
