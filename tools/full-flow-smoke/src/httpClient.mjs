import { randomUUID } from "node:crypto";

export class HttpError extends Error {
  constructor(message, details) {
    super(message);
    this.name = "HttpError";
    this.details = details;
  }
}

export function createHttpClient(baseUrl) {
  async function request({ method = "GET", path, token, body, query, headers = {} }) {
    const url = new URL(path, baseUrl);
    for (const [key, value] of Object.entries(query || {})) {
      if (value !== undefined && value !== null && value !== "") {
        url.searchParams.set(key, String(value));
      }
    }
    const requestHeaders = {
      Accept: "application/json",
      ...headers
    };
    if (body !== undefined) {
      requestHeaders["Content-Type"] = "application/json";
    }
    if (token) {
      requestHeaders.Authorization = `Bearer ${token}`;
    }
    if (["POST", "PUT", "PATCH", "DELETE"].includes(method) && !requestHeaders["Idempotency-Key"]) {
      requestHeaders["Idempotency-Key"] = `smoke-${randomUUID()}`;
    }

    const started = Date.now();
    const response = await fetch(url, {
      method,
      headers: requestHeaders,
      body: body === undefined ? undefined : JSON.stringify(body)
    });
    const durationMs = Date.now() - started;
    const text = await response.text();
    let json = null;
    if (text) {
      try {
        json = JSON.parse(text);
      } catch {
        json = { raw: text.slice(0, 2000) };
      }
    }
    const result = {
      method,
      path: `${url.pathname}${url.search}`,
      status: response.status,
      ok: response.ok,
      durationMs,
      json,
      data: unwrapResult(json),
      businessCode: json?.code ?? json?.status ?? null,
      message: json?.message ?? json?.error ?? null
    };
    if (!response.ok) {
      throw new HttpError(`HTTP ${response.status} for ${method} ${url.pathname}`, result);
    }
    if (json && Object.prototype.hasOwnProperty.call(json, "code") && ![0, "0", "SUCCESS", "OK"].includes(json.code)) {
      throw new HttpError(`Business code ${json.code} for ${method} ${url.pathname}`, result);
    }
    return result;
  }

  return { request };
}

function unwrapResult(json) {
  if (json && typeof json === "object" && Object.prototype.hasOwnProperty.call(json, "data")) {
    return json.data;
  }
  return json;
}

export function tokenFromLogin(data) {
  return data?.accessToken || data?.token || data?.access_token || null;
}

export function keyFields(value, keys) {
  const fields = {};
  for (const key of keys) {
    const candidate = value?.[key];
    if (candidate !== undefined && candidate !== null) {
      fields[key] = candidate;
    }
  }
  return fields;
}
