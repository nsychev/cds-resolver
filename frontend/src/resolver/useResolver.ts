import { useCallback, useEffect, useRef, useState } from 'react';
import { socketUrl } from '../base';
import { DEFAULT_VISUAL, mergeVisual } from '../layout/visual';
import { DEFAULT_SPEED } from './useAnimatedIndex';
import type { Board, ClientMessage, NavAction, ServerMessage, Status, Step, VisualState } from '../types';

export interface Connection {
  connected: boolean
  /** True once the server has refused the token outright, so retrying it is pointless. */
  unauthorized: boolean
  /** True once the server has said whether this client is the host. */
  greeted: boolean
  host: boolean
  visual: VisualState
  status: Status
  board: Board | null
  steps: Step[]
  /** Number of steps that have happened. */
  index: number
  total: number
  animate: boolean
  /** Increments on every new plan, so views can reset their animations. */
  planVersion: number
  /** Changes when the award template does; part of the award screen url. */
  awardRevision: number
  /** The fast-forward tempo the host has chosen, the same on every screen. */
  speed: number
  nav: (action: NavAction, animate?: boolean, index?: number) => void
  reload: () => void
  setSpeed: (speed: number) => void
}

const RECONNECT_DELAY = 1000;

/** Timeout on no pings. */
const SILENCE = 20_000;

/** How often to look at the clock. */
const WATCHDOG = 2000;

/** Forbidden WebSocket close code. */
const VIOLATED_POLICY = 1008;

export function useResolver(token: string): Connection {
  const socketRef = useRef<WebSocket | null>(null);
  const [connected, setConnected] = useState(false);
  const [unauthorized, setUnauthorized] = useState(false);
  const [greeted, setGreeted] = useState(false);
  const [host, setHost] = useState(false);
  const [visual, setVisual] = useState<VisualState>({ config: DEFAULT_VISUAL, error: null });
  const [status, setStatus] = useState<Status>({ state: 'loading', message: null, stale: false });
  const [board, setBoard] = useState<Board | null>(null);
  const [steps, setSteps] = useState<Step[]>([]);
  const [position, setPosition] = useState({ index: 0, total: 0, animate: false, version: 0 });
  const [awardRevision, setAwardRevision] = useState(0);
  const [speed, setSpeedState] = useState(DEFAULT_SPEED);
  // What the host had reloaded when this page came up.
  const reloadEpoch = useRef<number | null>(null);

  useEffect(() => {
    let closed = false;
    let reconnect: number | undefined;
    setUnauthorized(false);

    const open = () => {
      if (closed) return;
      // If ceremony had started, show actual state.
      let caughtUp = false;
      const address = socketUrl('/api/resolver');
      address.searchParams.set('token', token);
      const url = address.toString();
      console.info(`[resolver] connecting to ${url}`);
      const openedAt = Date.now();
      const socket = new WebSocket(url);
      socketRef.current = socket;

      let lastHeard = Date.now();
      let given = false;

      const giveUp = (why: string, retry = true) => {
        if (given) return;
        given = true;
        console.info(`[resolver] disconnected after ${Date.now() - openedAt}ms: ${why}${retry ? '; retrying' : ''}`);
        window.clearInterval(watchdog);
        socket.onclose = null;
        socket.onmessage = null;
        socket.onerror = null;
        try {
          socket.close();
        } catch {
          // Already gone; nothing to close.
        }
        if (socketRef.current === socket) socketRef.current = null;
        setConnected(false);
        setGreeted(false);
        if (retry && !closed) reconnect = window.setTimeout(open, RECONNECT_DELAY);
      };

      const watchdog = window.setInterval(() => {
        const silent = Date.now() - lastHeard;
        if (silent >= SILENCE) giveUp(`nothing heard for ${Math.round(silent / 1000)}s`);
      }, WATCHDOG);

      socket.onopen = () => {
        lastHeard = Date.now();
        console.info(`[resolver] connected after ${Date.now() - openedAt}ms`);
        setConnected(true);
      };
      socket.onclose = (event: CloseEvent) => {
        const reason = event.reason ? `, ${event.reason}` : '';
        if (event.code === VIOLATED_POLICY) {
          setUnauthorized(true);
          giveUp(`refused by the server${reason}`, false);
          return;
        }
        giveUp(`closed with code ${event.code}${reason}`);
      };
      socket.onerror = () => giveUp('the connection failed');
      socket.onmessage = (event: MessageEvent<string>) => {
        lastHeard = Date.now();
        const message = JSON.parse(event.data) as ServerMessage;
        switch (message.type) {
          case 'tick':
            // Nothing to do; hearing it at all is the point.
            break;
          case 'hello':
            setHost(message.host);
            setGreeted(true);
            break;
          case 'visual':
            setVisual({ config: mergeVisual(message.visual.config), error: message.visual.error });
            break;
          case 'status':
            if (reloadEpoch.current === null) {
              reloadEpoch.current = message.reloadEpoch;
            } else if (message.reloadEpoch > reloadEpoch.current) {
              console.info('[resolver] the host reloaded the contest; reloading this screen');
              window.location.reload();
              return;
            }
            setStatus({ state: message.state, message: message.message, stale: message.stale });
            break;
          case 'plan':
            setBoard(message.plan);
            setSteps([]);
            setAwardRevision(message.awardRevision);
            caughtUp = false;
            setPosition({ index: 0, total: message.plan.totalSteps, animate: false, version: message.version });
            break;
          case 'speed':
            setSpeedState(message.speed);
            break;
          case 'steps':
            setSteps((current) => {
              if (message.from > current.length) return current;
              return [...current.slice(0, message.from), ...message.steps];
            });
            break;
          case 'position':
            setPosition({
              index: message.index,
              total: message.total,
              animate: message.animate && caughtUp,
              version: message.version,
            });
            caughtUp = true;
            break;
        }
      };
    };

    open();
    return () => {
      closed = true;
      if (reconnect) window.clearTimeout(reconnect);
      socketRef.current?.close();
      socketRef.current = null;
    };
  }, [token]);

  const send = useCallback((message: ClientMessage) => {
    const socket = socketRef.current;
    if (socket?.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify(message));
    }
  }, []);

  const nav = useCallback(
    (action: NavAction, animate = true, index?: number) => send({ type: 'nav', action, animate, index }),
    [send],
  );
  const reload = useCallback(() => send({ type: 'reload' }), [send]);
  const setSpeed = useCallback((value: number) => send({ type: 'speed', speed: value }), [send]);

  return {
    connected,
    unauthorized,
    greeted,
    host,
    visual,
    status,
    board,
    steps,
    index: position.index,
    total: position.total,
    animate: position.animate,
    planVersion: position.version,
    awardRevision,
    speed,
    nav,
    reload,
    setSpeed,
  };
}
