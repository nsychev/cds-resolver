export const basePath = new URL('.', document.baseURI).pathname.replace(/\/+$/, '');

/** An absolute path inside this app. `path` starts with a slash. */
export function appUrl(path: string): string {
  return `${basePath}${path}`;
}

export function socketUrl(path: string): URL {
  const url = new URL(appUrl(path), window.location.href);
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:';
  return url;
}
