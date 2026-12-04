"use client";

import Link from "next/link";
import {FormEvent, useState} from "react";
import {ApiError, apiFetch} from "@/lib/api";
import {Button} from "@/components/ui/Button";
import {BrandIcon} from "@/components/ui/BrandIcon";

export default function RegisterPage() {
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [resending, setResending] = useState(false);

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
      const result = await apiFetch<{message: string}>("/api/auth/register", {
        method: "POST",
        body: {email, password},
      });
      setMessage(result.message);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "A regisztráció nem sikerült.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <main className="flex min-h-screen flex-col items-center justify-center px-4 py-10">
      <Link href="/" aria-label="MIRA főoldal" className="mb-2 flex items-center gap-2 text-3xl font-bold text-brand-950">
        <BrandIcon className="h-12 w-12 text-brand-600"/>
        <span>MIRA</span>
      </Link>
      <section className="mt-6 w-full max-w-sm rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
        <h2 className="text-2xl font-bold">Fiók létrehozása</h2>
        <p className="mt-2 text-sm text-slate-600">A regisztráció megerősítéséhez e-mailt küldünk.</p>
        <form className="mt-5 space-y-4" onSubmit={submit}>
          <label className="block text-sm font-medium text-slate-700">
            E-mail-cím
            <input type="email" autoComplete="email" required value={email}
                   onChange={(event) => setEmail(event.target.value)}
                   className="mt-1.5 w-full rounded-lg border border-slate-300 px-3 py-2.5 text-slate-900"/>
          </label>
          <label className="block text-sm font-medium text-slate-700">
            Jelszó (legalább 10 karakter)
            <input type="password" autoComplete="new-password" minLength={10} maxLength={128} required value={password}
                   onChange={(event) => setPassword(event.target.value)}
                   className="mt-1.5 w-full rounded-lg border border-slate-300 px-3 py-2.5 text-slate-900"/>
          </label>
          <label className="block text-sm font-medium text-slate-700">
            Jelszó újra
            <input type="password" autoComplete="new-password" minLength={10} maxLength={128} required value={confirmPassword}
                   onChange={(event) => setConfirmPassword(event.target.value)}
                   className="mt-1.5 w-full rounded-lg border border-slate-300 px-3 py-2.5 text-slate-900"/>
          </label>
          {error && <p role="alert" className="rounded-lg bg-rose-50 px-3 py-2 text-sm text-rose-800">{error}</p>}
          {message && <p role="status" className="rounded-lg bg-emerald-50 px-3 py-2 text-sm text-emerald-800">{message}</p>}
              {message && (
                <Button type="button" variant="secondary" className="w-full" disabled={resending}
                        onClick={async () => {
                          setResending(true);
                          setError(null);
                          try {
                            const result = await apiFetch<{message: string}>("/api/auth/resend-verification", {
                              method: "POST",
                              body: {email},
                            });
                            setMessage(result.message);
                          } catch (err) {
                            setError(err instanceof ApiError ? err.message : "Az e-mail újraküldése sikertelen.");
                          } finally {
                            setResending(false);
                          }
                        }}>
                  {resending ? "Küldés…" : "Megerősítő e-mail újraküldése"}
                </Button>
              )}
          <Button type="submit" className="w-full" disabled={busy}>
            {busy ? "Regisztráció…" : "Regisztráció"}
          </Button>
        </form>
        <p className="mt-4 text-center text-sm text-slate-600">
          Már van fiókod? <Link className="font-semibold text-brand-700 hover:underline" href="/auth/login">Bejelentkezés</Link>
        </p>
      </section>
    </main>
  );
}
