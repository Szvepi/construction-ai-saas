"use client";

import Image from "next/image";
import Link from "next/link";
import {FormEvent, useState} from "react";
import {useRouter} from "next/navigation";
import {ApiError, apiFetch} from "@/lib/api";
import {setToken} from "@/lib/auth";
import {Button} from "@/components/ui/Button";

export default function LoginPage() {
  const router = useRouter();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const result = await apiFetch<{token: string}>("/api/auth/login", {
        method: "POST",
        body: {email, password},
      });
      setToken(result.token);
      router.replace("/dashboard");
    } catch (err) {
      setError(err instanceof ApiError
        ? err.message
        : "A bejelentkezés nem sikerült. Ellenőrizd az adatokat, majd próbáld újra.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <main className="flex min-h-screen flex-col items-center justify-center px-4 py-10">
      <Image src="/logo.png" alt="MIRA logó" width={180} height={180}
             className="mb-2 h-36 w-36 object-contain" priority/>
      <h1 className="text-3xl font-bold text-brand-900">MIRA</h1>
      <p className="mt-2 text-center text-slate-600">Az okos asszisztens az építkezésen</p>
      <section className="mt-8 w-full max-w-sm rounded-2xl border border-slate-200 bg-white p-6 shadow-sm">
        <h2 className="text-2xl font-bold">Bejelentkezés</h2>
        <form className="mt-5 space-y-4" onSubmit={submit}>
          <label className="block text-sm font-medium text-slate-700">
            E-mail-cím
            <input type="email" autoComplete="email" required value={email}
                   onChange={(event) => setEmail(event.target.value)}
                   className="mt-1.5 w-full rounded-lg border border-slate-300 px-3 py-2.5 text-slate-900"/>
          </label>
          <label className="block text-sm font-medium text-slate-700">
            Jelszó
            <input type="password" autoComplete="current-password" required value={password}
                   onChange={(event) => setPassword(event.target.value)}
                   className="mt-1.5 w-full rounded-lg border border-slate-300 px-3 py-2.5 text-slate-900"/>
          </label>
          {error && <p role="alert" className="rounded-lg bg-rose-50 px-3 py-2 text-sm text-rose-800">{error}</p>}
          <Button type="submit" className="w-full" disabled={busy}>
            {busy ? "Bejelentkezés…" : "Bejelentkezés"}
          </Button>
        </form>
        <div className="mt-4 flex justify-between text-sm">
          <Link className="text-brand-700 hover:underline" href="/auth/forgot-password">Elfelejtett jelszó</Link>
          <Link className="font-semibold text-brand-700 hover:underline" href="/auth/register">Regisztráció</Link>
        </div>
      </section>
    </main>
  );
}
