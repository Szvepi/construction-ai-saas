import { API_BASE_URL } from "./config";
import { getToken } from "./auth";

export class ApiError extends Error {
  constructor(
    public status: number,
    message: string,
  ) {
    super(message);
  }
}

type RequestOptions = Omit<RequestInit, "body"> & { body?: unknown };

function fallbackErrorMessage(status: number): string {
  if (status === 401) return "A munkamenet lejárt. Jelentkezz be újra.";
  if (status === 403) return "Nincs jogosultságod ehhez a művelethez.";
  if (status === 404) return "A kért elem nem található.";
  if (status === 429) return "Túl sok kérés érkezett. Próbáld újra később.";
  if (status === 413) return "A hangfelvétel túl nagy. Próbálj rövidebb felvételt készíteni.";
  if (status === 502) return "A hang átírása nem sikerült. Próbáld újra később.";
  if (status >= 500) return "Szerverhiba történt. Próbáld újra később.";
  return "A kérés feldolgozása nem sikerült. Ellenőrizd a megadott adatokat.";
}

async function fetchWithLocalizedNetworkError(
  input: RequestInfo | URL,
  init?: RequestInit,
): Promise<Response> {
  try {
    return await fetch(input, init);
  } catch (error) {
    if (error instanceof TypeError) {
      throw new ApiError(0, "Nem sikerült kapcsolódni a szerverhez. Ellenőrizd az internetkapcsolatot.");
    }
    throw error;
  }
}

export async function apiFetch<T>(
  path: string,
  options: RequestOptions = {},
): Promise<T> {
  const { body, headers, ...rest } = options;
  const token = getToken();
  const res = await fetchWithLocalizedNetworkError(`${API_BASE_URL}${path}`, {
    ...rest,
    headers: {
      "Content-Type": "application/json",
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...headers,
    },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });

  if (!res.ok) {
    const err = await res.json().catch(() => null);
    throw new ApiError(res.status, err?.error ?? fallbackErrorMessage(res.status));
  }

  if (res.status === 204) return undefined as T;
  return res.json() as Promise<T>;
}

export async function apiFetchFormData<T>(
  path: string,
  body: FormData,
  options: Omit<RequestInit, "body" | "headers"> = {},
): Promise<T> {
  const token = getToken();
  const res = await fetchWithLocalizedNetworkError(`${API_BASE_URL}${path}`, {
    ...options,
    headers: token ? { Authorization: `Bearer ${token}` } : {},
    body,
  });

  if (!res.ok) {
    const err = await res.json().catch(() => null);
    throw new ApiError(res.status, err?.error ?? fallbackErrorMessage(res.status));
  }

  return res.json() as Promise<T>;
}

export async function apiFetchBlob(
  path: string,
  options: Omit<RequestInit, "body"> = {},
): Promise<Blob> {
  const token = getToken();
  const res = await fetchWithLocalizedNetworkError(`${API_BASE_URL}${path}`, {
    ...options,
    headers: {
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...options.headers,
    },
  });

  if (!res.ok) {
    const err = await res.json().catch(() => null);
    throw new ApiError(res.status, err?.error ?? fallbackErrorMessage(res.status));
  }

  return res.blob();
}
