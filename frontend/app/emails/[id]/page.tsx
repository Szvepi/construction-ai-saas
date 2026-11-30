"use client";

import {useCallback, useEffect, useRef, useState} from "react";
import Link from "next/link";
import {useParams, useRouter} from "next/navigation";
import {ApiError, apiFetch} from "@/lib/api";
import {isAuthenticated} from "@/lib/auth";
import type {EmailDetail} from "@/lib/types";
import {DashboardLayout} from "@/components/layout/DashboardLayout";
import {DraftPanel} from "@/components/emails/DraftPanel";
import {EmailSourcePanel} from "@/components/emails/EmailSourcePanel";
import {QuoteProgressBar, type QuoteProgressData} from "@/components/emails/QuoteProgressBar";
import {Button} from "@/components/ui/Button";

type PdfPreview = {
    url: string;
    draftId: number;
};

export default function EmailDetailPage() {
    const params = useParams();
    const router = useRouter();
    const emailId = Number(params.id);
    const [email, setEmail] = useState<EmailDetail | null>(null);
    const [loading, setLoading] = useState(true);
    const [error, setError] = useState<string | null>(null);
    const [bodyRefreshError, setBodyRefreshError] = useState<string | null>(null);
    const [hasUnsavedChanges, setHasUnsavedChanges] = useState(false);
    const [pendingNavigation, setPendingNavigation] = useState<string | null>(null);
    const [pdfPreview, setPdfPreview] = useState<PdfPreview | null>(null);
    const [scrollToPdfPreview, setScrollToPdfPreview] = useState(false);
    const [quoteProgress, setQuoteProgress] = useState<QuoteProgressData | null>(null);
    const pdfPreviewRef = useRef<HTMLElement | null>(null);

    const handlePdfPreviewChange = useCallback((preview: PdfPreview | null, shouldScroll = false) => {
        setPdfPreview(preview);
        setScrollToPdfPreview(Boolean(preview && shouldScroll));
    }, []);

    useEffect(() => {
        if (!pdfPreview || !scrollToPdfPreview) return;
        const frame = window.requestAnimationFrame(() => {
            pdfPreviewRef.current?.scrollIntoView({behavior: "smooth", block: "start"});
            setScrollToPdfPreview(false);
        });
        return () => window.cancelAnimationFrame(frame);
    }, [pdfPreview, scrollToPdfPreview]);

    const loadEmail = useCallback(async () => {
        try {
            let data = await apiFetch<EmailDetail>(`/api/emails/${emailId}`);
            setBodyRefreshError(null);
            if (data.source === "GMAIL" && !data.bodyText?.trim() && data.category !== "SPAM") {
                try {
                    data = await apiFetch<EmailDetail>(`/api/emails/${emailId}/refresh-body`, {method: "POST"});
                } catch (refreshError) {
                    if (refreshError instanceof ApiError && refreshError.status === 401) {
                        router.push("/auth/login");
                        return;
                    }
                    setBodyRefreshError(
                        refreshError instanceof ApiError
                            ? refreshError.message
                            : "A levél tartalmát nem sikerült újra betölteni a Gmailből.",
                    );
                }
            }
            setEmail(data);
            setError(null);
        } catch (err) {
            if (err instanceof ApiError && err.status === 401) {
                router.push("/auth/login");
                return;
            }
            setError(err instanceof ApiError ? err.message : "Az e-mail betöltése sikertelen.");
        }
    }, [emailId, router]);

    useEffect(() => {
        if (!isAuthenticated()) {
            router.push("/auth/login");
            return;
        }
        if (!Number.isInteger(emailId) || emailId <= 0) {
            setError("Érvénytelen e-mail azonosító.");
            setLoading(false);
            return;
        }
        loadEmail().finally(() => setLoading(false));
    }, [emailId, router, loadEmail]);

    useEffect(() => {
        if (!hasUnsavedChanges) return;

        function preventAccidentalUnload(event: BeforeUnloadEvent) {
            event.preventDefault();
            event.returnValue = "";
        }

        function confirmInternalNavigation(event: MouseEvent) {
            if (event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) {
                return;
            }
            if (!(event.target instanceof Element)) return;
            const anchor = event.target.closest("a[href]");
            if (!anchor) return;

            const destination = new URL(anchor.getAttribute("href") ?? "", window.location.href);
            if (destination.origin !== window.location.origin
                || (destination.pathname === window.location.pathname && destination.search === window.location.search)) {
                return;
            }
            event.preventDefault();
            event.stopPropagation();
            event.stopImmediatePropagation();
            setPendingNavigation(`${destination.pathname}${destination.search}${destination.hash}`);
        }

        window.addEventListener("beforeunload", preventAccidentalUnload);
        document.addEventListener("click", confirmInternalNavigation, true);
        return () => {
            window.removeEventListener("beforeunload", preventAccidentalUnload);
            document.removeEventListener("click", confirmInternalNavigation, true);
        };
    }, [hasUnsavedChanges]);

    return (
        <DashboardLayout>
            <main className="mx-auto max-w-[1600px] px-4 py-5 sm:px-6 sm:py-7 xl:px-8">
                <div className="mb-5 flex flex-wrap items-center justify-between gap-3">
                    <Link
                        href="/dashboard/emails"
                        className="inline-flex items-center gap-2 rounded-lg py-1 text-sm font-medium text-brand-700 hover:text-brand-800"
                    >
                        <svg className="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" aria-hidden="true">
                            <path d="m15 18-6-6 6-6M9 12h11" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"/>
                        </svg>
                        Vissza az ajánlatkérésekhez
                    </Link>
                    {hasUnsavedChanges && (
                        <span className="rounded-full border border-amber-200 bg-amber-50 px-3 py-1 text-xs font-semibold text-amber-800">
                            Nem mentett módosítások
                        </span>
                    )}
                </div>

                {loading && (
                    <div className="grid gap-5 xl:grid-cols-[minmax(320px,0.85fr)_minmax(0,1.65fr)]">
                        <div className="h-[420px] animate-pulse rounded-2xl border border-slate-200 bg-white"/>
                        <div className="h-[620px] animate-pulse rounded-2xl border border-slate-200 bg-white"/>
                    </div>
                )}
                {error && (
                    <div role="alert" className="rounded-2xl border border-rose-200 bg-rose-50 px-5 py-4 text-sm text-rose-800">
                        {error}
                    </div>
                )}
                {!loading && !error && email && (
                    <>
                        <div className="mb-5">
                            <p className="text-xs font-semibold uppercase tracking-wide text-brand-700">MIRA · Ajánlatkészítő</p>
                            <h1 className="mt-1 text-2xl font-semibold tracking-tight text-slate-900 sm:text-3xl">
                                Levél részlete és ajánlat
                            </h1>
                            <p className="mt-1 text-sm text-slate-500">
                                Ellenőrizd az eredeti kérést, majd készítsd elő az ajánlatot.
                            </p>
                        </div>

                        {!email.replied && quoteProgress && <QuoteProgressBar progress={quoteProgress}/>}

                        {bodyRefreshError && (
                            <div role="alert" className="mb-5 rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-900">
                                A levél tartalma nem tölthető be a Gmailből: {bodyRefreshError}
                            </div>
                        )}

                        <div className="grid min-w-0 items-start gap-5 xl:grid-cols-[minmax(320px,0.85fr)_minmax(0,1.65fr)]">
                            <EmailSourcePanel email={email}/>
                            {email.replied ? (
                                <section className="rounded-2xl border border-emerald-200 bg-emerald-50 p-5">
                                    <h2 className="font-semibold text-emerald-900">A levél megválaszolva</h2>
                                    <p className="mt-1 text-sm text-emerald-800">
                                        Ehhez a megkereséshez már készült válasz.
                                    </p>
                                </section>
                            ) : (
                                <DraftPanel
                                    emailId={email.id}
                                    email={email}
                                    onSent={() => loadEmail()}
                                    onDirtyChange={setHasUnsavedChanges}
                                    onPdfPreviewChange={handlePdfPreviewChange}
                                    onProgressChange={setQuoteProgress}
                                />
                            )}
                        </div>
                        {pdfPreview && (
                            <section
                                id="pdf-preview"
                                ref={pdfPreviewRef}
                                className="mt-3 scroll-mt-24 overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm">
                                <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-100 px-4 py-3 sm:px-5">
                                    <div>
                                        <h2 className="text-sm font-semibold text-slate-900">PDF árajánlat előnézete</h2>
                                        <p className="mt-0.5 text-xs text-slate-500">A megnyitás és letöltés a jelenlegi PDF alapján történik.</p>
                                    </div>
                                    <a
                                        href={pdfPreview.url}
                                        download={`arajanlat-${pdfPreview.draftId}.pdf`}
                                        className="inline-flex h-9 items-center justify-center rounded-lg border border-slate-200 px-3 text-sm font-semibold text-slate-700 hover:bg-slate-50"
                                    >
                                        PDF letöltése
                                    </a>
                                </div>
                                <iframe
                                    title="Árajánlat PDF-előnézete"
                                    src={pdfPreview.url}
                                    className="h-[min(75vh,760px)] min-h-[420px] w-full bg-slate-100"
                                />
                            </section>
                        )}
                    </>
                )}
            </main>
            {pendingNavigation && (
                <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-950/40 p-4">
                    <section
                        role="dialog"
                        aria-modal="true"
                        aria-labelledby="unsaved-navigation-title"
                        className="w-full max-w-md rounded-2xl bg-white p-6 shadow-2xl"
                    >
                        <div className="flex h-11 w-11 items-center justify-center rounded-full bg-amber-100 text-amber-800"
                             aria-hidden="true">
                            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" className="h-5 w-5">
                                <path d="M12 8v4m0 4h.01M10.3 3.9 1.8 18.5A1.7 1.7 0 0 0 3.3 21h17.4a1.7 1.7 0 0 0 1.5-2.5L13.7 3.9a2 2 0 0 0-3.4 0Z"
                                      strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"/>
                            </svg>
                        </div>
                        <h2 id="unsaved-navigation-title" className="mt-4 text-lg font-semibold text-slate-900">
                            Nem mentett módosítások
                        </h2>
                        <p className="mt-2 text-sm leading-6 text-slate-600">
                            Mentsd el a kiegészítést vagy az ajánlatot, mielőtt továbblépsz. Ha elveted a módosításokat,
                            azok elvesznek.
                        </p>
                        <div className="mt-6 flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">
                            <Button autoFocus onClick={() => setPendingNavigation(null)}>
                                Maradok, folytatom a szerkesztést
                            </Button>
                            <Button
                                variant="secondary"
                                onClick={() => {
                                    const destination = pendingNavigation;
                                    setPendingNavigation(null);
                                    if (destination) router.push(destination);
                                }}
                            >
                                Elvetés és továbblépés
                            </Button>
                        </div>
                    </section>
                </div>
            )}
        </DashboardLayout>
    );
}
