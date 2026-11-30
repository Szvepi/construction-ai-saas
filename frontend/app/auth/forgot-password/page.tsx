"use client";

import Link from "next/link";
import {FormEvent, useState} from "react";
import {ApiError, apiFetch} from "@/lib/api";
import {Button} from "@/components/ui/Button";

export default function ForgotPasswordPage() {
  const [email, setEmail] = useState("");
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(null);
    setBusy(true);
    try {
      const result = await apiFetch<{message: string}>("/api/auth/forgot-password", {
        method: "POST",
        body: {email},
      });
      setMessage(result.message);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "A kérés nem sikerült.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <main className="flex min-h-screen items-center justify-center px-4 py-10">
      <section className="w-full max-w-sm rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
        <h1 className="text-2xl font-bold">Jelszó visszaállítása</h1>
        <p className="mt-2 text-sm text-slate-600">Add meg a fiókod e-mail-címét. Ha aktív fiók tartozik hozzá, útmutatót küldünk.</p>
        <form className="mt-5 space-y-4" onSubmit={submit}>
          <label className="block text-sm font-medium text-slate-700">
            E-mail-cím
            <input type="email" autoComplete="email" required value={email}
                   onChange={(event) => setEmail(event.target.value)}
                   className="mt-1.5 w-full rounded-lg border border-slate-300 px-3 py-2.5 text-slate-900"/>
          </label>
          {error && <p role="alert" className="text-sm text-rose-700">{error}</p>}
          {message && <p role="status" className="rounded-lg bg-emerald-50 px-3 py-2 text-sm text-emerald-800">{message}</p>}
          <Button type="submit" className="w-full" disabled={busy}>{busy ? "Küldés…" : "Visszaállító e-mail kérése"}</Button>
        </form>
        <Link href="/auth/login" className="mt-5 inline-block text-sm font-semibold text-brand-700 hover:underline">Vissza a bejelentkezéshez</Link>
      </section>
    </main>
  );
}
