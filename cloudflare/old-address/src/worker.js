// Passes calls from older builds of the game on to the leaderboard's new address. See README.md.
const TARGET = 'https://arcskip.codeavirata.in';

export default {
  async fetch(request) {
    const url = new URL(request.url);
    if (!url.pathname.startsWith('/api/')) return new Response('{"error":"not found"}', { status: 404, headers: { 'content-type': 'application/json' } });
    const headers = new Headers(request.headers);
    headers.delete('host');
    headers.set('x-player-ip', request.headers.get('cf-connecting-ip') || '');
    const body = request.method === 'GET' || request.method === 'HEAD' ? undefined : await request.arrayBuffer();
    try {
      return await fetch(TARGET + url.pathname + url.search, { method: request.method, headers, body, redirect: 'manual' });
    } catch {
      // 503 makes the game keep the score or the purchase and send it again later
      return new Response('{"error":"try later"}', { status: 503, headers: { 'content-type': 'application/json', 'retry-after': '60' } });
    }
  },
};
