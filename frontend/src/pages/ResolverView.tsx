import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { AwardScreen } from '../components/AwardScreen';
import { Controls } from '../components/Controls';
import { Scoreboard } from '../components/Scoreboard';
import { cssVariables } from '../layout/visual';
import { replay } from '../resolver/replay';
import { awardUrl, upcomingTeams, useAwardPrefetch } from '../resolver/useAwardPrefetch';
import { stepSpeed, useAnimatedIndex } from '../resolver/useAnimatedIndex';
import { useResolver } from '../resolver/useResolver';
import type { NavAction, Role } from '../types';

interface Props {
  role: Role
  token: string
  onTokenRejected?: (token: string) => void
}

function useScreenSettings() {
  return useMemo(() => {
    const params = new URLSearchParams(window.location.search);
    const number = (name: string) => {
      const raw = params.get(name);
      if (raw === null) return null;
      const value = Number(raw);
      return Number.isFinite(value) ? value : null;
    };
    return {
      scale: number('scale'),
      rows: number('rows'),
      cursorRow: number('cursorRow'),
      noControls: params.has('noControls'),
    };
  }, []);
}

export function ResolverView({ role, token, onTokenRejected }: Props) {
  const connection = useResolver(token);
  const screen = useScreenSettings();
  const { shown, holdMove, flyingTeam, fast, jumped, settled, skip } = useAnimatedIndex(
    connection.index,
    connection.animate,
    connection.steps,
    connection.planVersion,
    connection.speed,
  );
  const [controlsVisible, setControlsVisible] = useState(!screen.noControls);
  const page = useRef<HTMLDivElement>(null);

  useEffect(() => {
    // Reclaim focus from award's <object>.
    const reclaim = () => {
      if (document.activeElement instanceof HTMLObjectElement) {
        page.current?.focus({ preventScroll: true });
      }
    };
    document.addEventListener('focusin', reclaim);
    window.addEventListener('focus', reclaim);
    // It's possible we'll get no event at all.
    const watch = window.setInterval(reclaim, 500);
    return () => {
      document.removeEventListener('focusin', reclaim);
      window.removeEventListener('focus', reclaim);
      window.clearInterval(watch);
    };
  }, []);

  useEffect(() => {
    if (connection.unauthorized || (role === 'host' && connection.greeted && !connection.host)) {
      onTokenRejected?.(token);
    }
  }, [role, token, connection.unauthorized, connection.greeted, connection.host, onTokenRejected]);

  const { board, steps, host, reload, visual, speed, setSpeed } = connection;
  const { nav: send, index } = connection;
  // A fast forward is not stacked on one that is still playing: the press is ignored. The index
  // it was pressed at goes along, so that the server can drop a second press that set off before
  // the first one reached this screen.
  const nav = useCallback(
    (action: NavAction, animate?: boolean, at?: number) => {
      if (action === 'nextGroup') {
        if (!settled) return;
        send(action, animate, index);
      } else {
        send(action, animate, at);
      }
    },
    [send, settled, index],
  );
  const view = useMemo(
    () => (board ? replay(board, steps, shown, { holdMove }) : null),
    [board, steps, shown, holdMove],
  );

  const awardRevision = useMemo(
    () => ({ plan: connection.planVersion, template: connection.awardRevision }),
    [connection.planVersion, connection.awardRevision],
  );
  useAwardPrefetch(board, awardRevision, upcomingTeams(view?.order ?? [], view?.cursor ?? -1), token);

  useEffect(() => {
    document.title = board ? board.contest.name : 'Resolver';
  }, [board]);

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'h' || event.key === 'H') {
        setControlsVisible(visible => !visible);
        event.preventDefault();
        return;
      }
      if (event.key === 'f' || event.key === 'F') {
        if (document.fullscreenElement) void document.exitFullscreen();
        else void document.documentElement.requestFullscreen();
        event.preventDefault();
        return;
      }

      if (!host) return;
      const forward = event.key === 'ArrowRight' || event.key === ' ' || event.key === 'PageDown';
      const back = event.key === 'ArrowLeft' || event.key === 'PageUp';
      // `event.code` as well as the key: on a layout where `<` and `>` are not where a US
      // keyboard has them, Shift and the comma key still mean what the host expects.
      const slower = event.key === '<' || (event.shiftKey && event.code === 'Comma');
      const faster = event.key === '>' || (event.shiftKey && event.code === 'Period');
      if (forward) {
        // Shift opens the next problem outright, skipping the step that only arms it.
        if (event.ctrlKey || event.metaKey) nav('nextGroup', !event.shiftKey);
        else if (event.shiftKey) nav('nextReveal', false);
        else nav('next');
      } else if (back) {
        nav(event.ctrlKey || event.metaKey ? 'prevGroup' : 'prev', !event.shiftKey);
      } else if (event.key === '0') {
        nav('reset', false);
      } else if ((event.ctrlKey || event.metaKey) && (event.key === 'e' || event.key === 'E')) {
        nav('end', false);
      } else if (slower || faster) {
        setSpeed(stepSpeed(speed, faster ? 1 : -1));
      } else if (event.key === 'Escape') {
        skip();
      } else if (event.key === 'r' || event.key === 'R') {
        reload();
      } else {
        return;
      }
      event.preventDefault();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [host, nav, reload, skip, speed, setSpeed]);

  if (connection.status.state === 'error') {
    return <Message title="Cannot resolve this contest" detail={connection.status.message} />;
  }
  if (!board || !view) {
    return (
      <Message
        title="Loading the contest"
        detail={connection.connected ? connection.status.message : 'connecting to the server'}
      />
    );
  }

  return (
    <div className="screen" ref={page} tabIndex={-1} style={cssVariables(visual.config)}>
      {!connection.connected && <div className="offline-dot" title="not connected to the resolver" />}

      {visual.config.css.length > 0 && <style>{visual.config.css.join('\n')}</style>}
      <div className={host && controlsVisible ? 'board-area board-area--with-controls' : 'board-area'}>
        <Scoreboard
          board={board}
          view={view}
          flyingTeam={flyingTeam}
          fast={fast}
          speed={speed}
          jumped={jumped}
          visual={visual.config}
          minRows={screen.rows ?? visual.config.rows}
          fontScale={screen.scale ?? visual.config.fontScale}
          cursorRow={screen.cursorRow ?? visual.config.cursorRow}
        />
      </div>
      {view.award && (
        <AwardScreen
          source={awardUrl(view.award.team, view.award.awards, awardRevision, token)}
          award={view.award.awards.join(', ')}
        />
      )}
      {host && controlsVisible && (
        <Controls
          stale={connection.status.stale}
          visualError={visual.error}
          connected={connection.connected}
          speed={speed}
          nav={nav}
          reload={reload}
          setSpeed={setSpeed}
          onHide={() => setControlsVisible(false)}
        />
      )}
    </div>
  );
}

function Message({ title, detail }: { title: string, detail?: string | null }) {
  return (
    <div className="message">
      <h1>{title}</h1>
      {detail && <p>{detail}</p>}
    </div>
  );
}
