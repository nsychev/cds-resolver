import { useCallback, useEffect, useRef, useState } from 'react';
import type { Step } from '../types';

/** Milliseconds. Kept here so the feel of the resolving can be tuned in one place. */
export const TIMING = {
  /** How long the result sits still before the team sets off. */
  settle: 350,
  /** How long the team takes to climb to its new place. */
  move: 1000,
  /** A step that only moves the cursor or arms a cell. */
  step: 220,

  fastSettle: 90,
  fastMove: 320,
  fastStep: 70,
  /**
   * A beat after a team is fully resolved while fast forwarding, so teams do not blur into each
   * other. One resolving animation long, by design.
   */
  fastTeam: 90 + 320,

  /** Longer jumps are applied at once instead of being played out. */
  maxAnimated: 140,
};

const sleep = (ms: number) => new Promise(resolve => setTimeout(resolve, ms));

export interface Animation {
  /** Number of steps currently on the screen; lags behind the target while animating. */
  shown: number
  /** True while the result is shown but the team has not been moved yet. */
  holdMove: boolean
  /**
   * The team on its way to a new place. It keeps the highlight and stays on top of the rows it
   * flies over until it has landed, and only then does the next team light up.
   */
  flyingTeam: string | null
  /** True while several steps are being played out at once, which runs at a quicker tempo. */
  fast: boolean
  /** True when the screen has caught up with the host. */
  settled: boolean
  /** Abandon the animation and jump to where the host is. */
  skip: () => void
}

export function useAnimatedIndex(target: number, animate: boolean, steps: Step[], planVersion: number): Animation {
  const [shown, setShownState] = useState(0);
  const [holdMove, setHoldMove] = useState(false);
  const [flyingTeam, setFlyingTeam] = useState<string | null>(null);
  const [fast, setFast] = useState(false);
  const shownRef = useRef(0);
  const started = useRef(false);
  const skipRef = useRef(false);

  const setShown = useCallback((value: number) => {
    shownRef.current = value;
    setShownState(value);
  }, []);

  const clear = useCallback(() => {
    setHoldMove(false);
    setFlyingTeam(null);
  }, []);

  useEffect(() => {
    started.current = false;
    skipRef.current = false;
    clear();
    setShown(0);
  }, [planVersion, setShown, clear]);

  const reachable = Math.min(target, steps.length);

  useEffect(() => {
    let cancelled = false;

    const run = async () => {
      // Whatever was in flight is superseded: a new run means the host has moved on, and they
      // must not be left looking at a highlight that belongs to the previous step.
      clear();
      const from = shownRef.current;
      const distance = reachable - from;
      const instant = !animate
        || !started.current
        || skipRef.current
        || distance <= 0
        || distance > TIMING.maxAnimated;
      started.current = true;
      if (instant) {
        skipRef.current = false;
        clear();
        setShown(reachable);
        return;
      }

      const quick = distance > 1;
      setFast(quick);
      const t = quick
        ? { settle: TIMING.fastSettle, move: TIMING.fastMove, step: TIMING.fastStep, team: TIMING.fastTeam }
        : { settle: TIMING.settle, move: TIMING.move, step: TIMING.step, team: 0 };

      for (let i = from; i < reachable; i++) {
        const step = steps[i];
        if (step.type === 'reveal') {
          const moves = step.to !== step.from;
          // The result appears at once: the cell has been blinking since it was armed.
          setHoldMove(moves);
          setFlyingTeam(moves ? step.team : null);
          setShown(i + 1);
          await sleep(t.settle);
          if (cancelled) return;
          if (moves) {
            setHoldMove(false);
            await sleep(t.move);
            if (cancelled) return;
            setFlyingTeam(null);
          }
        } else {
          setShown(i + 1);
          await sleep(step.type === 'cursorUp' ? Math.max(t.step, t.team) : t.step);
        }
        if (cancelled) return;
        if (skipRef.current) break;
      }
      if (skipRef.current) {
        skipRef.current = false;
        clear();
        setShown(reachable);
      }
    };

    void run();
    return () => {
      cancelled = true;
    };
  }, [reachable, animate, steps, setShown, clear]);

  const skip = useCallback(() => {
    skipRef.current = true;
  }, []);

  return { shown, holdMove, flyingTeam, fast, settled: shown === reachable, skip };
}
