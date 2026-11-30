"use client";

import Link from "next/link";
import {FormEvent, useEffect, useState} from "react";
import {ApiError, apiFetch} from "@/lib/api";
import {Button} from "@/components/ui/Button";

export default function ResetPasswordPage() {
  const [token, setToken] = useState("");
  const [password, setPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    setToken(new URLSearchParams(window.location.hash.slice(1)).get("token") ?? "");
    window.history.replaceState({}, document.title, window.location.pathname);
  }, []);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(null);
    setMessage(null);
    if (password !== confirmPassword) {
      setError("A két jelszó nem egyezik.");
      return;
    }
    setBusy(true);
    try {
      const result = await apiFetch<{message: string}>("/api/auth/reset-password", {
        method: "POST",
        body: {token, password},
      });
      setMessage(result.message);
      setToken("");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "A jelszó visszaállítása nem sikerült.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <main className="flex min-h-screen items-center justify-center px-4 py-10">
      <section className="w-full max-w-sm rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
        <h1 className="text-2xl font-bold">Új jelszó beállítása</h1>
        {token ? (
          <form className="mt-5 space-y-4" onSubmit={submit}>
            <label className="block text-sm font-medium text-slate-700">
              Új jelszó (legalább 10 karakter)
              <input type="password" autoComplete="new-password" minLength={10} maxLength={128} required value={password}
                     onChange={(event) => setPassword(event.target.value)}
                     className="mt-1.5 w-full rounded-lg border border-slate-300 px-3 py-2.5 text-slate-900"/>
            </label>
            <label className="block text-sm font-medium text-slate-700">
              Új jelszó újra
              <input type="password" autoComplete="new-password" minLength={10} maxLength={128} required value={confirmPassword}
                     onChange={(event) => setConfirmPassword(event.target.value)}
                     className="mt-1.5 w-full rounded-lg border border-slate-300 px-3 py-2.5 text-slate-900"/>
            </label>
            {error && <p role="alert" className="text-sm text-rose-700">{error}</p>}
            {message && <p role="status" className="rounded-lg bg-emerald-50 px-3 py-2 text-sm text-emerald-800">{message}</p>}
            <Button type="submit" className="w-full" disabled={busy}>{busy ? "Mentés…" : "Jelszó mentése"}</Button>
          </form>
        ) : <p className="mt-4 text-sm text-rose-700">A jelszó-visszaállító hivatkozás hiányzik vagy lejárt.</p>}
        <Link href="/auth/login" className="mt-5 inline-block text-sm font-semibold text-brand-700 hover:underline">Tovább a bejelentkezéshez</Link>
      </section>
    </main>
  );
}
