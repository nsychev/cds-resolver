import { memo } from 'react';
import type { Row, Team } from '../types';
import { ProblemCell } from './ProblemCell';

interface Props {
  team: Team
  row: Row
  rank: number
  position: number
  rowHeight: number
  current: boolean
  /** Column that is currently animating, or -1. */
  armed: number
  /** True while this row is climbing. */
  flying: boolean
  /** Column of the cell that has just been revealed, or -1. */
  revealed: number
  /** True once this team has been called out as having qualified for the next stage. */
  announced: boolean
  background: string
  medal: string | null
}

/**
 * The first line contains team name, the second line contains its result.
 */
export const TeamRow = memo(function TeamRow(props: Props) {
  const { team, row, rank, position, rowHeight, current, armed, flying, revealed, announced, background, medal } = props;
  const classes = ['row'];
  if (flying) classes.push('row--flying');
  if (announced) classes.push('row--announced');
  if (current) classes.push('row--current');
  if (medal) classes.push(`row--${medal}`);

  return (
    <div
      className={classes.join(' ')}
      style={{
        transform: `translateY(${position * rowHeight}px)`,
        ...(current || announced ? {} : { background }),
      }}
    >
      <div className="row__name">{team.fullName || team.displayName}</div>
      <div className="row__results">
        <div className="row__rank">{rank > 0 ? rank : ''}</div>
        {row.cells.map((cell, index) => (
          <ProblemCell
            key={index}
            cell={cell}
            armed={index === armed}
            revealed={index === revealed}
          />
        ))}
        <div />
        <div className="row__solved">{row.solved}</div>
        <div className="row__penalty">{row.penalty}</div>
      </div>
    </div>
  );
});
