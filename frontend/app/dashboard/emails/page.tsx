"use client";

import {useCallback, useEffect, useRef, useState} from "react";
import {useRouter} from "next/navigation";
import {ApiError, apiFetch} from "@/lib/api";
import {isAuthenticated} from "@/lib/auth";
import type {AppFeatures, GmailStatus} from "@/lib/types";
import {DashboardLayout} from "@/components/layout/DashboardLayout";
import {EmailList} from "@/components/emails/EmailList";
import {GmailConnectBanner} from "@/components/emails/GmailConnectBanner";
import {Button} from "@/components/ui/Button";

type RefreshStatus =
    | "IN_PROGRESS"
    | "WAITING"
    | "RECONNECT_REQUIRED"
    | "RESUMABLE_ERROR"
    | "FAILED"
    | "INITIAL_COMPLETE"
    | "NO_NEW_EMAILS"
    | "COMPLETE";

export default function DashboardPage() {
    const router = useRouter();
    const [gmailStatus, setGmailStatus] = useState<GmailStatus | null>(null);
    const [gmailEnabled, setGmailEnabled] = useState(false);
    const [showManualForm, setShowManualForm] = useState(false);
    const [manualSubject, setManualSubject] = useState("");
    const [manualText, setManualText] = useState("");
    const [manualRecipient, setManualRecipient] = useState("");
    const [manualError, setManualError] = useState<string | null>(null);
    const [creatingManual, setCreatingManual] = useState(false);
    const [loading, setLoading] = useState(true);
    const [refreshing, setRefreshing] = useState(false);
    const [error, setError] = useState<string | null>(null);
    const [refreshMessage, setRefreshMessage] = useState<string | null>(null);
    const [refreshError, setRefreshError] = useState<string | null>(null);
    const [refreshStatus, setRefreshStatus] = useState<RefreshStatus | null>(null);
    const [refreshNeedsReconnect, setRefreshNeedsReconnect] = useState(false);
    const [emailRefreshKey, setEmailRefreshKey] = useState(0);
    const refreshInFlight = useRef(false);

    const loadData = useCallback(async () => {
        try {
            const features = await apiFetch<AppFeatures>("/api/features");
            setGmailEnabled(features.gmailEnabled);
            const status = features.gmailEnabled
                ? await apiFetch<GmailStatus>("/api/gmail/status")
                : null;
            setGmailStatus(status);
            return status;
        } catch (err) {
            if (err instanceof ApiError && err.status === 401) {
                router.push("/auth/login");
                return null;
            }
            setError(err instanceof ApiError ? err.message : "Betöltés sikertelen");
            return null;
        }
    }, [router]);

    const handleRefresh = useCallback(async () => {
        if (refreshInFlight.current) {
            return;
        }
        refreshInFlight.current = true;
        setRefreshing(true);
        setRefreshError(null);
        setRefreshMessage(null);
        setRefreshNeedsReconnect(false);
        setRefreshStatus("IN_PROGRESS");
        try {
            const result = await apiFetch<{
                fetchedCount: number;
                processedCount: number;
                hasMore: boolean;
                complete: boolean;
                inProgress: boolean;
                waiting: boolean;
                retryAt: string | null;
                reconnectRequired: boolean;
                phase: string;
                message: string;
            }>("/api/emails/refresh", {method: "POST"});
            if (result.reconnectRequired) {
                setRefreshNeedsReconnect(true);
                setRefreshStatus("RECONNECT_REQUIRED");
                setRefreshError(result.message);
                setRefreshMessage(null);
            } else if (result.phase === "FAILED") {
                setRefreshStatus("FAILED");
                setRefreshError(result.message);
                setRefreshMessage(null);
            } else if (result.waiting) {
                setRefreshStatus("WAITING");
                setRefreshMessage(
                    `${result.message}${result.retryAt ? ` Következő próbálkozás: ${new Date(result.retryAt).toLocaleTimeString("hu-HU")}.` : ""}`,
                );
            } else if (result.phase === "INITIAL_COMPLETE") {
                setRefreshStatus("INITIAL_COMPLETE");
                setRefreshMessage(`${result.message} ${result.fetchedCount} új levél importálva.`);
            } else if (result.inProgress || result.hasMore) {
                setRefreshStatus("IN_PROGRESS");
                setRefreshMessage(`${result.message} ${result.fetchedCount} új levél importálva ebben a körben.`);
            } else if (result.phase === "HISTORY" && result.fetchedCount === 0) {
                setRefreshStatus("NO_NEW_EMAILS");
                setRefreshMessage(result.message);
            } else {
                setRefreshStatus("COMPLETE");
                setRefreshMessage(`${result.message} ${result.fetchedCount} új levél importálva.`);
            }
            await loadData();
            if (result.fetchedCount > 0) {
                setEmailRefreshKey((current) => current + 1);
            }
        } catch (err) {
            if (err instanceof ApiError && err.status === 401) {
                router.push("/auth/login");
                return;
            }
            if (err instanceof ApiError && err.status === 424) {
                setRefreshNeedsReconnect(true);
                setRefreshStatus("RECONNECT_REQUIRED");
            } else if (err instanceof ApiError && err.status >= 500) {
                setRefreshStatus("RESUMABLE_ERROR");
                setRefreshError(`${err.message} A szinkron állapota megőrződött. Újrapróbálással folytatható.`);
            } else {
                setRefreshStatus("FAILED");
            }
            if (!(err instanceof ApiError && err.status >= 500)) {
                setRefreshError(err instanceof ApiError ? err.message : "Frissítés sikertelen");
            }
        } finally {
            setRefreshing(false);
            refreshInFlight.current = false;
        }
    }, [loadData, router]);

    useEffect(() => {
        if (!isAuthenticated()) {
            router.push("/auth/login");
            return;
        }
        let pollingTimer: number | undefined;
        let cancelled = false;
        void loadData().then((status) => {
            if (cancelled) {
                return;
            }
            setLoading(false);
            if (!status?.connected) {
                return;
            }
            void handleRefresh();
            pollingTimer = window.setInterval(() => {
                void handleRefresh();
            }, 30_000);
        });
        return () => {
            cancelled = true;
            if (pollingTimer !== undefined) {
                window.clearInterval(pollingTimer);
            }
        };
    }, [router, loadData, handleRefresh]);

    async function handleConnect() {
        try {
            const {authorizationUrl} = await apiFetch<{ authorizationUrl: string }>(
                "/api/gmail/connect",
            );
            window.location.href = authorizationUrl;
        } catch (err) {
            setError(err instanceof ApiError ? err.message : "Kapcsolódás sikertelen");
        }
    }

    async function createManualRequest(event: React.FormEvent<HTMLFormElement>) {
        event.preventDefault();
        setManualError(null);
        setCreatingManual(true);
        try {
            const created = await apiFetch<{ id: number }>("/api/emails/manual", {
                method: "POST",
                body: {
                    subject: manualSubject,
                    requestText: manualText,
                    customerEmail: manualRecipient,
                },
            });
            router.push(`/emails/${created.id}`);
        } catch (err) {
            setManualError(err instanceof ApiError ? err.message : "A munka mentése sikertelen.");
        } finally {
            setCreatingManual(false);
        }
    }

    return (
        <DashboardLayout>
            <main className="mx-auto max-w-[1320px] space-y-6 px-4 py-6 sm:px-6 lg:px-8">
                {gmailEnabled && <GmailConnectBanner
                    status={gmailStatus}
                    onConnect={handleConnect}
                />}
                <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
                    <div>
                        <h1 className="text-2xl font-semibold tracking-tight text-slate-900">Ajánlatkészítés</h1>
                        <p className="mt-1 text-sm text-slate-500">Rögzítsd a munka részleteit, vagy kezeld a beérkező
                            ajánlatkéréseket.</p>
                    </div>
                    <div className="flex w-full flex-col gap-2 sm:w-auto sm:flex-row">
                        <Button onClick={() => setShowManualForm((open) => !open)} className="w-full sm:w-auto">
                            Új ajánlatkészítés
                        </Button>
                        {gmailEnabled && <Button
                            variant="secondary"
                            onClick={handleRefresh}
                            disabled={refreshing || !gmailStatus?.connected}
                            className="w-full sm:w-auto"
                        >
                            {refreshing ? "Frissítés…" : "E-mailek frissítése"}
                        </Button>}
                    </div>
                </div>
                {showManualForm && (
                    <form onSubmit={createManualRequest}
                          className="space-y-4 rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
                        <div>
                            <h2 className="font-semibold text-slate-900">Új munka rögzítése</h2>
                            <p className="mt-1 text-sm text-slate-600">Írd le az elvégzendő munkát; az ügyfél
                                e-mail-címét később, küldés előtt is megadhatod.</p>
                        </div>
                        <label className="block text-sm font-medium text-slate-700">
                            Munka címe (nem kötelező)
                            <input value={manualSubject} onChange={(event) => setManualSubject(event.target.value)}
                                   maxLength={500}
                                   className="mt-1.5 w-full rounded-lg border border-slate-300 px-3 py-2.5"/>
                        </label>
                        <label className="block text-sm font-medium text-slate-700">
                            Ügyfél e-mail-címe (nem kötelező)
                            <input type="email" value={manualRecipient}
                                   onChange={(event) => setManualRecipient(event.target.value)}
                                   maxLength={255}
                                   className="mt-1.5 w-full rounded-lg border border-slate-300 px-3 py-2.5"/>
                        </label>
                        <label className="block text-sm font-medium text-slate-700">
                            Munka leírása
                            <textarea required value={manualText}
                                      onChange={(event) => setManualText(event.target.value)}
                                      maxLength={50000} rows={8}
                                      className="mt-1.5 w-full rounded-lg border border-slate-300 px-3 py-2.5"/>
                            <span className="mt-1 block text-sm font-normal text-slate-600">
                                Minél részletesebben írod le az elvégzendő munkát, annál pontosabb árajánlatot
                                tudunk készíteni. Ha tudod, add meg a mennyiségeket és a mértékegységeket is
                                (például 20 m² burkolás, 3 ajtó festése).
                            </span>
                        </label>
                        {manualError && <p role="alert" className="text-sm text-rose-700">{manualError}</p>}
                        <div className="flex justify-end gap-2">
                            <Button type="button" variant="secondary"
                                    onClick={() => setShowManualForm(false)}>Mégse</Button>
                            <Button type="submit" disabled={creatingManual || !manualText.trim()}>
                                {creatingManual ? "Mentés…" : "Munka mentése"}
                            </Button>
                        </div>
                    </form>
                )}
                {error && <p className="text-sm text-red-600">{error}</p>}
                {refreshMessage && (
                    <p role="status" className={`rounded-xl border px-4 py-3 text-sm ${
                        refreshStatus === "WAITING"
                            ? "border-amber-200 bg-amber-50 text-amber-900"
                            : refreshStatus === "IN_PROGRESS"
                                ? "border-sky-200 bg-sky-50 text-sky-900"
                                : "border-emerald-200 bg-emerald-50 text-emerald-800"
                    }`}>
                        {refreshMessage}
                    </p>
                )}
                {refreshError && (
                    <div role="alert"
                         className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-800">
                        <span>{refreshError}</span>
                        <button
                            type="button"
                            onClick={handleRefresh}
                            disabled={refreshing}
                            className="font-semibold underline underline-offset-2 disabled:opacity-50"
                        >
                            {refreshing ? "Újrapróbálás…" : "Újrapróbálás"}
                        </button>
                        {refreshNeedsReconnect && (
                            <button
                                type="button"
                                onClick={handleConnect}
                                className="font-semibold underline underline-offset-2"
                            >
                                Gmail újracsatlakoztatása
                            </button>
                        )}
                    </div>
                )}
                {loading ? (
                    <div className="h-36 animate-pulse rounded-2xl border border-slate-200 bg-white"/>
                ) : (
                    <EmailList
                        gmailEnabled={gmailEnabled}
                        gmailConnected={Boolean(gmailStatus?.connected)}
                        refreshKey={emailRefreshKey}
                        onEmailUpdated={() => setEmailRefreshKey((current) => current + 1)}
                    />
                )}
            </main>
        </DashboardLayout>
    );
}
