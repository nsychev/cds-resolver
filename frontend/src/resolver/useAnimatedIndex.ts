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

  /**
   * Fast forwarding, at 1x. The host picks the tempo (`SPEEDS`), and every one of these is
   * divided by it, so the default 2x is half of what is written here.
   */
  /** The cell blinks before its result is shown. */
  fastArm: 60,
  /** The result is on the screen and the row has not set off yet. */
  fastSettle: 120,
  /** The climb. */
  fastMove: 640,
  /** Anything else: the start of the resolving, an award, a team called out. */
  fastStep: 140,
  /**
   * What one beat of the ceremony is worth while fast forwarding: either a team that has nothing
   * left to open, or one cell of a team that has. The parts of opening a cell add up to exactly
   * this, so the pace does not change when the cursor reaches a team with frozen cells — it is
   * the same beat, spent on the cells instead of on the team.
   */
  fastTeam: 60 + 120 + 640,

  /**
   * A tab in the background has its timers slowed down by the browser and falls behind. If it is
   * further behind than this many steps when it is shown again, it applies the rest at once;
   * otherwise it keeps playing from where it is.
   */
  hiddenLag: 20,
};

/** The tempos the host can choose between, slowest first. */
export const SPEEDS = [1, 1.5, 2, 2.5, 3];

export const DEFAULT_SPEED = 2;

/** Comparing the speed the server reports against a step of our own. */
const EPSILON = 0.001;

/** How long each part of a fast forward takes at `speed`. */
export function fastTiming(speed: number) {
  const scale = speed > 0 ? speed : DEFAULT_SPEED;
  return {
    arm: Math.round(TIMING.fastArm / scale),
    settle: Math.round(TIMING.fastSettle / scale),
    move: Math.round(TIMING.fastMove / scale),
    step: Math.round(TIMING.fastStep / scale),
    team: Math.round(TIMING.fastTeam / scale),
    // A cell whose result leaves the row where it was is given the beat the climb would have
    // taken, so that every cell of a team takes the same time to open.
    hold: Math.round(TIMING.fastMove / scale),
  };
}

/**
 * The next step up or down from `current`.
 *
 * Takes the first step past the current speed rather than an index, because the speed comes from
 * the server and need not be one of ours: another client, or a later build, may have set it to
 * anything in range.
 */
export function stepSpeed(current: number, direction: 1 | -1): number {
  const ordered = direction > 0 ? SPEEDS : [...SPEEDS].reverse();
  const next = ordered.find(value =>
    direction > 0 ? value > current + EPSILON : value < current - EPSILON);
  return next ?? current;
}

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
  /**
   * True for the frame that applies a jump the screen is not playing out. Nothing should move on
   * its own then: the standings are simply somewhere else now.
   */
  jumped: boolean
  /** True when the screen has caught up with the host. */
  settled: boolean
  /** Abandon the animation and jump to where the host is. */
  skip: () => void
}

export function useAnimatedIndex(
  target: number,
  animate: boolean,
  steps: Step[],
  planVersion: number,
  speed: number,
): Animation {
  const [shown, setShownState] = useState(0);
  const [holdMove, setHoldMove] = useState(false);
  const [flyingTeam, setFlyingTeam] = useState<string | null>(null);
  const [fast, setFast] = useState(false);
  const [jumped, setJumped] = useState(false);
  const shownRef = useRef(0);
  const started = useRef(false);
  const skipRef = useRef(false);
  // Read inside the loop instead of being a dependency of it: a fast forward that is already
  // running picks up the new tempo at its next step, rather than being torn down and restarted
  // with a team halfway up the screen.
  const speedRef = useRef(speed);
  const reachableRef = useRef(0);
  // Bumped to restart the playback, which then applies everything at once (see `skipRef`).
  const [resync, setResync] = useState(0);
  useEffect(() => {
    speedRef.current = speed;
  }, [speed]);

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
    reachableRef.current = reachable;
  }, [reachable]);

  useEffect(() => {
    const onVisible = () => {
      if (document.hidden) return;
      if (reachableRef.current - shownRef.current > TIMING.hiddenLag) {
        skipRef.current = true;
        setResync(n => n + 1);
      }
    };
    document.addEventListener('visibilitychange', onVisible);
    return () => document.removeEventListener('visibilitychange', onVisible);
  }, []);

  useEffect(() => {
    let cancelled = false;

    const run = async () => {
      // Whatever was in flight is superseded: a new run means the host has moved on, and they
      // must not be left looking at a highlight that belongs to the previous step.
      clear();
      const from = shownRef.current;
      const distance = reachable - from;
      const atOnce = !animate
        || !started.current
        || skipRef.current
        || distance <= 0;
      started.current = true;
      if (atOnce) {
        skipRef.current = false;
        clear();
        // Teams that are not being resolved are carried along by this jump — a climb here lands
        // several places from where it set off, and the rows it passed are somewhere else again.
        // Letting that play out as a transition shows the hall a scramble of rows sliding to
        // places that were never a step of the ceremony, the climbing row among them, which
        // reads as that row going back and starting over.
        setJumped(true);
        setShown(reachable);
        // Two frames: the first paints the jump, the second lets transitions back in without
        // animating the jump that has just been painted.
        requestAnimationFrame(() => requestAnimationFrame(() => {
          if (!cancelled) setJumped(false);
        }));
        return;
      }

      setJumped(false);

      const quick = distance > 1;
      setFast(quick);

      // When the team now under the cursor got there. A run that starts in the middle of a team
      // has no such moment: the hall has been looking at that team since before this press.
      let cursorAt = Number.NEGATIVE_INFINITY;

      for (let i = from; i < reachable; i++) {
        const t = quick
          ? fastTiming(speedRef.current)
          : {
              arm: TIMING.step,
              settle: TIMING.settle,
              move: TIMING.move,
              step: TIMING.step,
              team: 0,
              hold: 0,
            };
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
            // A team whose first frozen cell is a `+` would otherwise set off before the hall has
            // read who it is. However quickly the cell was opened, the row climbs no earlier than
            // one beat after the cursor reached the team — which is what the pause before a team
            // used to be worth.
            const early = cursorAt + t.team - performance.now();
            if (early > 0) {
              await sleep(early);
              if (cancelled) return;
            }
            setHoldMove(false);
            await sleep(t.move);
            if (cancelled) return;
            setFlyingTeam(null);
            // The cursor is a place in the standings, not a team: the row this one has just
            // climbed out of belongs to the next team to be resolved, which has this moment
            // become the team the hall is looking at. There is no step saying so.
            cursorAt = performance.now();
          } else if (t.hold > 0) {
            await sleep(t.hold);
            if (cancelled) return;
          }
        } else if (step.type === 'cursorUp') {
          setShown(i + 1);
          cursorAt = performance.now();
          // A team with frozen cells gets no pause of its own while fast forwarding: it starts
          // opening them at once, and what the pause would have taken is spent on the cells.
          // Stepping by hand keeps the pause, where it is a beat the host asked for.
          const opens = quick && steps[i + 1]?.type === 'focus';
          await sleep(opens ? 0 : Math.max(t.step, t.team));
        } else {
          setShown(i + 1);
          if (step.type === 'start') cursorAt = performance.now();
          await sleep(step.type === 'focus' ? t.arm : t.step);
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
  }, [reachable, animate, steps, setShown, clear, resync]);

  const skip = useCallback(() => {
    skipRef.current = true;
  }, []);

  return { shown, holdMove, flyingTeam, fast, jumped, settled: shown === reachable, skip };
}
