export async function api(path, options = {}) {
  const res = await fetch('/api' + path, {
    headers: { 'Content-Type': 'application/json', ...(options.headers || {}) },
    ...options,
  });
  const text = await res.text();
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch { data = text; }
  if (!res.ok) {
    const msg = (data && data.message) || (typeof data === 'string' ? data : '') || res.statusText;
    const err = new Error(msg);
    err.status = res.status;
    err.correlationId = res.headers.get('X-Correlation-Id') || (data && data.correlationId);
    throw err;
  }
  return data;
}

export const post = (path, body) => api(path, { method: 'POST', body: JSON.stringify(body || {}) });
export const get = (path) => api(path);
