"use client";

import Link from "next/link";
import {useEffect, useState} from "react";
import {ApiError, apiFetch} from "@/lib/api";

export default function VerifyEmailPage() {
  const [message, setMessage] = useState("E-mail-cím megerősítése folyamatban…");
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    const token = new URLSearchParams(window.location.hash.slice(1)).get("token");
    window.history.replaceState({}, document.title, window.location.pathname);
    if (!token) {
      setMessage("A megerősítő hivatkozás hiányzik vagy érvénytelen.");
      setFailed(true);
      return;
    }
    void apiFetch<{message: string}>("/api/auth/verify-email", {method: "POST", body: {token}})
      .then((result) => setMessage(result.message))
      .catch((error: unknown) => {
        setMessage(error instanceof ApiError ? error.message : "A megerősítés nem sikerült.");
        setFailed(true);
      });
  }, []);

  return (
    <main className="flex min-h-screen items-center justify-center px-4">
      <section className="w-full max-w-md rounded-2xl border border-slate-200 bg-white p-6 text-center shadow-sm">
        <h1 className="text-2xl font-bold text-slate-900">E-mail-cím megerősítése</h1>
        <p role={failed ? "alert" : "status"} className="mt-4 text-sm text-slate-700">{message}</p>
        <Link href="/auth/login" className="mt-6 inline-block font-semibold text-brand-700 hover:underline">Tovább a bejelentkezéshez</Link>
      </section>
    </main>
  );
}
