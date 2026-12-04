"use client";

import Image from "next/image";
import Link from "next/link";
import { FormEvent, useState } from "react";
import { useRouter } from "next/navigation";
import { ApiError, apiFetch } from "@/lib/api";
import { setToken } from "@/lib/auth";
import { BrandIcon } from "@/components/ui/BrandIcon";
import styles from "./login.module.css";

type LoginIconName = "bolt" | "chart" | "shield" | "mail" | "lock" | "eye" | "eyeOff" | "arrow";

function LoginIcon({ name }: { name: LoginIconName }) {
  const paths: Record<LoginIconName, React.ReactNode> = {
    bolt: <path d="M13 2 4 14h7l-1 8 10-13h-7z" />,
    chart: <><path d="M3 21h4v-7H3zm7 0h4V10h-4zm7 0h4V6h-4z" /><path d="m3 10 6-5 4 2 8-5" /></>,
    shield: <><path d="M12 22s8-4 8-11V5l-8-3-8 3v6c0 7 8 11 8 11z" /><path d="m9 12 2 2 4-4" /></>,
    mail: <><rect x="3" y="5" width="18" height="14" rx="2" /><path d="m4 7 8 6 8-6" /></>,
    lock: <><rect x="4" y="10" width="16" height="11" rx="2" /><path d="M8 10V7a4 4 0 0 1 8 0v3m-4 5v2" /></>,
    eye: <><path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z" /><circle cx="12" cy="12" r="3" /></>,
    eyeOff: <><path d="m3 3 18 18M10.6 10.6a2 2 0 0 0 2.8 2.8" /><path d="M9.9 5.2A10.7 10.7 0 0 1 12 5c6.5 0 10 7 10 7a14.5 14.5 0 0 1-3.1 3.9M6.2 6.2C3.5 8 2 12 2 12s3.5 7 10 7a10.7 10.7 0 0 0 3-.4" /></>,
    arrow: <><path d="M4 12h16" /><path d="m14 6 6 6-6 6" /></>,
  };

  return <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">{paths[name]}</svg>;
}

const benefits: { icon: LoginIconName; title: string }[] = [
  { icon: "bolt", title: "Gyors munkafolyamat" },
  { icon: "chart", title: "Átlátható projektek" },
  { icon: "shield", title: "Megbízható adatvédelem" },
];

export default function LoginPage() {
  const router = useRouter();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const result = await apiFetch<{ token: string }>("/api/auth/login", {
        method: "POST",
        body: { email, password },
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
    <main className={styles.page}>
      <div className={styles.backdrop} aria-hidden="true">
        <Image src="/landing-house_2.png" alt="" fill priority sizes="100vw" />
      </div>
      <div className={styles.layout}>
        <section className={styles.welcome} aria-label="Üdvözlünk a MIRA rendszerben">
          <Link className={styles.logo} href="/" aria-label="MIRA főoldal">
            <BrandIcon />
            <span>MIRA</span>
          </Link>
          <div className={styles.welcomeContent}>
            <h1>Üdvözlünk<br />a <span>MIRA</span> rendszerben!</h1>
            <p className={styles.welcomeText}>Okos megoldások az építkezések hatékonyabb tervezéséhez és kezeléséhez.</p>
            <div className={styles.benefits}>
              {benefits.map((benefit) => (
                <div className={styles.benefit} key={benefit.title}>
                  <span className={styles.benefitIcon}><LoginIcon name={benefit.icon} /></span>
                  <span>{benefit.title}</span>
                </div>
              ))}
            </div>
          </div>
        </section>

        <section className={styles.card}>
          <h2>Bejelentkezés</h2>
          <p className={styles.cardSubtitle}>Folytatáshoz jelentkezz be fiókodba</p>
          <form className={styles.form} onSubmit={submit}>
            <label className={styles.field}>
              <span className={styles.fieldIcon}><LoginIcon name="mail" /></span>
              <span className={styles.visuallyHidden}>E-mail-cím</span>
              <input
                type="email"
                autoComplete="email"
                placeholder="E-mail-cím"
                required
                value={email}
                onChange={(event) => setEmail(event.target.value)}
              />
            </label>
            <label className={styles.field}>
              <span className={styles.fieldIcon}><LoginIcon name="lock" /></span>
              <span className={styles.visuallyHidden}>Jelszó</span>
              <input
                type={showPassword ? "text" : "password"}
                autoComplete="current-password"
                placeholder="Jelszó"
                required
                value={password}
                onChange={(event) => setPassword(event.target.value)}
              />
              <button
                className={styles.passwordToggle}
                type="button"
                aria-label={showPassword ? "Jelszó elrejtése" : "Jelszó megjelenítése"}
                aria-pressed={showPassword}
                onClick={() => setShowPassword((visible) => !visible)}
              >
                <LoginIcon name={showPassword ? "eyeOff" : "eye"} />
              </button>
            </label>
            <div className={styles.formOptions}>
              <Link href="/auth/forgot-password">Elfelejtett jelszó?</Link>
            </div>
            {error && <p className={styles.error} role="alert">{error}</p>}
            <button className={styles.submitButton} type="submit" disabled={busy}>
              {busy ? "Bejelentkezés…" : "Bejelentkezés"}
              {!busy && <LoginIcon name="arrow" />}
            </button>
          </form>
          <p className={styles.register}>
            Nincs még fiókod? <Link href="/auth/register">Regisztráció</Link>
          </p>
        </section>
      </div>
    </main>
  );
}
