import { useCallback, useEffect, useRef, useState } from 'react';
import { appUrl } from '../base';
import type { Role } from '../types';
import { ResolverView } from './ResolverView';

const COPY: Record<Role, { title: string, placeholder: string, button: string }> = {
  host: {
    title: 'Presenter Login',
    placeholder: 'Host password',
    button: 'Start',
  },
  view: {
    title: 'Spectator Login',
    placeholder: 'View password',
    button: 'Watch',
  },
};

type State
  = | { kind: 'checking' }
    | { kind: 'form', error: string | null }
    | { kind: 'ready', token: string };

const UNAUTHORIZED = Symbol('unauthorized');

async function requestToken(role: Role, password?: string): Promise<string | typeof UNAUTHORIZED> {
  const response = await fetch(appUrl(`/api/${role}/token`), {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(password === undefined ? {} : { password }),
    cache: 'no-store',
  });
  if (response.status === 401) return UNAUTHORIZED;
  if (!response.ok) throw new Error(`the server answered ${response.status}`);
  const body = (await response.json()) as { token: string };
  return body.token;
}

export function Session({ role }: { role: Role }) {
  const [state, setState] = useState<State>({ kind: 'checking' });
  const [password, setPassword] = useState('');
  const copy = COPY[role];
  const storageKey = `resolver.${role}Token`;
  // Guards against asking the server for a token it then refuses, over and over.
  const refused = useRef<string | null>(null);

  const authenticate = useCallback(async (value?: string, reason?: string) => {
    try {
      const token = await requestToken(role, value);
      if (token === UNAUTHORIZED) {
        setState({ kind: 'form', error: value === undefined ? reason ?? null : 'Wrong password' });
        return;
      }
      if (token === refused.current) {
        setState({ kind: 'form', error: 'Internal error: can not use fresh token' });
        return;
      }
      sessionStorage.setItem(storageKey, token);
      setState({ kind: 'ready', token });
    } catch (error) {
      setState({ kind: 'form', error: error instanceof Error ? error.message : 'Cannot reach the server' });
    }
  }, [role, storageKey]);

  useEffect(() => {
    const stored = sessionStorage.getItem(storageKey);
    if (stored) {
      setState({ kind: 'ready', token: stored });
      return;
    }
    void authenticate();
  }, [authenticate, storageKey]);

  const forget = useCallback((token: string) => {
    refused.current = token;
    sessionStorage.removeItem(storageKey);
    setState({ kind: 'checking' });
    void authenticate(undefined, 'Please sign in again');
  }, [authenticate, storageKey]);

  if (state.kind === 'ready') {
    return <ResolverView role={role} token={state.token} onTokenRejected={forget} />;
  }
  if (state.kind === 'checking') {
    return (
      <div className="message">
        <h1>Checking access</h1>
      </div>
    );
  }

  return (
    <div className="message">
      <form
        className="login"
        onSubmit={(event) => {
          event.preventDefault();
          void authenticate(password);
        }}
      >
        <h1>{copy.title}</h1>
        <input
          type="password"
          value={password}
          autoFocus
          placeholder={copy.placeholder}
          onChange={event => setPassword(event.target.value)}
        />
        {state.error && <p className="login__error">{state.error}</p>}
        <button type="submit">{copy.button}</button>
      </form>
    </div>
  );
}
