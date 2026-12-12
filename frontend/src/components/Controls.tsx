import { SPEEDS } from '../resolver/useAnimatedIndex';
import type { NavAction } from '../types';

interface Props {
  stale: boolean
  /** Set when `visual-config.json` could not be read. */
  visualError: string | null
  connected: boolean
  speed: number
  nav: (action: NavAction, animate?: boolean, index?: number) => void
  reload: () => void
  setSpeed: (speed: number) => void
  onHide: () => void
}

export function Controls({ stale, visualError, connected, speed, nav, reload, setSpeed, onHide }: Props) {
  return (
    <div className="controls">
      <button type="button" onClick={() => nav('prev')} title="Left: undo last step">
        &larr;
      </button>
      <button type="button" onClick={() => nav('next')} title="Right: step">
        &rarr;
      </button>
      <button
        type="button"
        onClick={() => nav('nextGroup')}
        title="Ctrl+Right: auto-resolve until the next problem group"
      >
        Ctrl&nbsp;&rarr;
      </button>
      <button
        type="button"
        onClick={() => nav('nextReveal', false)}
        title="Shift+Right: step without animation"
      >
        Shift&nbsp;&rarr;
      </button>

      <span className="controls__speed" title="Shift+, and Shift+. : how fast Ctrl+Right resolves">
        {SPEEDS.map(value => (
          <button
            key={value}
            type="button"
            className={value === speed ? 'controls__speed-step controls__speed-step--on' : 'controls__speed-step'}
            onClick={() => setSpeed(value)}
          >
            {value}
            &times;
          </button>
        ))}
      </span>

      <button type="button" onClick={() => nav('reset', false)} title="0: start from the beginning">
        reset
      </button>
      {stale && (
        <button type="button" className="controls__stale" onClick={reload} title="The contest data has changed">
          reload data
        </button>
      )}
      {visualError && <span className="controls__offline" title={visualError}>bad visual config</span>}
      {!connected && <span className="controls__offline">reconnecting&hellip;</span>}
      <button type="button" onClick={onHide} title="H: hide controls">
        hide
      </button>
    </div>
  );
}
