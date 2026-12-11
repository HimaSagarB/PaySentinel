export class ApiError extends Error {
  constructor(
    message: string,
    public status: number,
  ) {
    super(message);
  }
}

let refreshing: Promise<void> | undefined;
async function send(
  path: string,
  options: RequestInit = {},
  checkoutToken?: string,
): Promise<Response> {
  const headers = new Headers(options.headers);
  headers.set("Accept", "application/json");
  if (options.body && !headers.has("Content-Type"))
    headers.set("Content-Type", "application/json");
  if (checkoutToken) headers.set("X-Checkout-Token", checkoutToken);
  else if (options.method && options.method !== "GET") {
    const csrfResponse = await fetch("/api/v1/auth/csrf", {
      credentials: "same-origin",
    });
    if (!csrfResponse.ok)
      throw new ApiError(
        "Could not initialize request protection.",
        csrfResponse.status,
      );
    const csrf = (await csrfResponse.json()) as {
      token: string;
      headerName: string;
    };
    headers.set(csrf.headerName, csrf.token);
  }
  return fetch("/api/v1" + path, {
    ...options,
    headers,
    credentials: "same-origin",
  });
}

export async function api<T>(
  path: string,
  options: RequestInit = {},
  checkoutToken?: string,
): Promise<T> {
  let response = await send(path, options, checkoutToken);
  if (
    response.status === 401 &&
    !checkoutToken &&
    (!path.startsWith("/auth/") || path === "/auth/me")
  ) {
    refreshing ??= send("/auth/refresh", { method: "POST" })
      .then((r) => {
        if (!r.ok) throw new ApiError("Please sign in to continue.", 401);
      })
      .finally(() => {
        refreshing = undefined;
      });
    await refreshing;
    response = await send(path, options, checkoutToken);
  }
  if (!response.ok) {
    const error = (await response.json().catch(() => null)) as {
      detail?: string;
    } | null;
    throw new ApiError(
      error?.detail ?? `Request failed (HTTP ${response.status}).`,
      response.status,
    );
  }
  return response.status === 204
    ? (undefined as T)
    : (response.json() as Promise<T>);
}

export const post = (value?: unknown): RequestInit => ({
  method: "POST",
  ...(value === undefined ? {} : { body: JSON.stringify(value) }),
});
