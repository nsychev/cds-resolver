import type { NavAction } from '../types';

interface Props {
  stale: boolean
  /** Set when `visual-config.json` could not be read. */
  visualError: string | null
  connected: boolean
  nav: (action: NavAction, animate?: boolean, index?: number) => void
  reload: () => void
  onHide: () => void
}

export function Controls({ stale, visualError, connected, nav, reload, onHide }: Props) {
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
