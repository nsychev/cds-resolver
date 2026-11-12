import { useCallback, useEffect, useRef } from 'react';
import { appUrl } from '../base';
import type { Board } from '../types';

export function awardUrl(team: string, awards: string[], revision: Revision, token: string): string {
  const named = awards.map(award => `&award=${encodeURIComponent(award)}`).join('');
  const query = `team=${encodeURIComponent(team)}${named}`;
  return appUrl(`/api/award.svg?${query}&v=${revision.plan}.${revision.template}&token=${encodeURIComponent(token)}`);
}

export interface Revision {
  plan: number
  template: number
}

const TIMEOUT = 5000;
const LOOKAHEAD = 2;

/** Preloads one award screen. */
function warm(url: string, cancelled: () => boolean): Promise<void> {
  return new Promise((resolve) => {
    const object = document.createElement('object');
    object.type = 'image/svg+xml';
    object.data = url;
    object.setAttribute('aria-hidden', 'true');
    object.style.cssText = 'position:fixed;left:-9999px;top:0;width:1px;height:1px;opacity:0';

    let done = false;
    const watch = setInterval(() => {
      if (cancelled()) finish();
    }, 100);
    const finish = () => {
      if (done) return;
      done = true;
      clearTimeout(timer);
      clearInterval(watch);
      object.remove();
      resolve();
    };
    const timer = setTimeout(finish, TIMEOUT);

    object.onload = finish;
    // A screen that fails to load still works, it just loads again when it is shown.
    object.onerror = finish;
    document.body.appendChild(object);
  });
}

/**
 * Preloads a few next teams.
 */
export function useAwardPrefetch(board: Board | null, revision: Revision, upcoming: string[], token: string): void {
  const warmed = useRef(new Set<string>());
  const queue = useRef<string[]>([]);
  const running = useRef(false);
  const stopped = useRef(false);

  const pump = useCallback(async () => {
    if (running.current) return;
    running.current = true;
    try {
      for (;;) {
        const url = queue.current.shift();
        if (url === undefined || stopped.current) return;
        await warm(url, () => stopped.current);
      }
    } finally {
      running.current = false;
    }
  }, []);

  // A new plan invalidates every url, so nothing warmed for the old one is worth remembering.
  const stamp = `${revision.plan}.${revision.template}`;

  useEffect(() => {
    warmed.current = new Set();
    queue.current = [];
  }, [stamp]);

  useEffect(() => {
    stopped.current = false;
    return () => {
      stopped.current = true;
    };
  }, []);

  const key = upcoming.join(' ');

  useEffect(() => {
    if (!board) return;

    // One certificate per team, naming everything that team won.
    const awardsOf = new Map(board.contest.teams.map(team => [team.id, team.awards]));
    for (const id of key.split(' ')) {
      const awards = awardsOf.get(id) ?? [];
      if (awards.length === 0) continue;
      const url = awardUrl(id, awards, revision, token);
      if (warmed.current.has(url)) continue;
      warmed.current.add(url);
      queue.current.push(url);
    }

    void pump();
  }, [board, revision, stamp, key, token, pump]);
}

export function upcomingTeams(order: string[], cursor: number): string[] {
  if (cursor < 0) return [];
  return order.slice(Math.max(0, cursor - LOOKAHEAD), cursor + 1).reverse();
}
