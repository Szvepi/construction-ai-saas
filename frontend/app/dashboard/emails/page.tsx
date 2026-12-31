"use client";

import {useCallback, useEffect, useRef, useState} from "react";
import {useRouter} from "next/navigation";
import {ApiError, apiFetch, apiFetchFormData} from "@/lib/api";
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

type DictationStatus = "IDLE" | "REQUESTING" | "RECORDING" | "TRANSCRIBING";

const MAX_DICTATION_DURATION_MS = 2 * 60 * 1000;
const MAX_DICTATION_BYTES = 25_000_000;

function appendTranscript(current: string, transcript: string): string {
    if (!current) return transcript;
    return `${current}${current.endsWith("\n") ? "" : "\n"}${transcript}`;
}

function recordingFilename(contentType: string): string {
    const type = contentType.split(";", 2)[0].toLowerCase();
    const extension = type === "audio/mp4" ? "mp4"
        : type === "audio/mpeg" ? "mp3"
            : type === "audio/wav" || type === "audio/x-wav" ? "wav"
                : type === "audio/ogg" ? "ogg"
                    : type === "audio/flac" ? "flac" : "webm";
    return `recording.${extension}`;
}

export default function DashboardPage() {
    const router = useRouter();
    const [gmailStatus, setGmailStatus] = useState<GmailStatus | null>(null);
    const [gmailEnabled, setGmailEnabled] = useState(false);
    const [showManualForm, setShowManualForm] = useState(false);
    const [manualSubject, setManualSubject] = useState("");
    const [manualText, setManualText] = useState("");
    const [manualRecipient, setManualRecipient] = useState("");
    const [manualError, setManualError] = useState<string | null>(null);
    const [dictationError, setDictationError] = useState<string | null>(null);
    const [dictationMessage, setDictationMessage] = useState<string | null>(null);
    const [dictationStatus, setDictationStatus] = useState<DictationStatus>("IDLE");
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
    const recorderRef = useRef<MediaRecorder | null>(null);
    const recordingStreamRef = useRef<MediaStream | null>(null);
    const recordingChunksRef = useRef<Blob[]>([]);
    const recordingTimeoutRef = useRef<number | null>(null);
    const transcriptionAbortRef = useRef<AbortController | null>(null);
    const mountedRef = useRef(false);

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

    useEffect(() => {
        mountedRef.current = true;
        return () => {
            mountedRef.current = false;
            if (recordingTimeoutRef.current !== null) {
                window.clearTimeout(recordingTimeoutRef.current);
            }
            const recorder = recorderRef.current;
            if (recorder) {
                recorder.ondataavailable = null;
                recorder.onstop = null;
                recorder.onerror = null;
                if (recorder.state !== "inactive") recorder.stop();
            }
            recordingStreamRef.current?.getTracks().forEach((track) => track.stop());
            recordingStreamRef.current = null;
            transcriptionAbortRef.current?.abort();
        };
    }, []);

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
        if (dictationStatus !== "IDLE") return;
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

    function stopDictation() {
        const recorder = recorderRef.current;
        if (!recorder || recorder.state === "inactive") return;
        if (recordingTimeoutRef.current !== null) {
            window.clearTimeout(recordingTimeoutRef.current);
            recordingTimeoutRef.current = null;
        }
        recorder.stop();
    }

    async function transcribeRecording(blob: Blob) {
        if (blob.size === 0) {
            setDictationError("Nem készült hangfelvétel. Próbáld meg újra.");
            setDictationStatus("IDLE");
            return;
        }
        if (blob.size > MAX_DICTATION_BYTES) {
            setDictationError("A hangfelvétel túl nagy. Próbálj rövidebb felvételt készíteni.");
            setDictationStatus("IDLE");
            return;
        }

        setDictationStatus("TRANSCRIBING");
        setDictationError(null);
        const formData = new FormData();
        formData.append("file", blob, recordingFilename(blob.type));
        const abortController = new AbortController();
        transcriptionAbortRef.current = abortController;
        try {
            const result = await apiFetchFormData<{ text: string }>(
                "/api/speech/transcriptions",
                formData,
                {signal: abortController.signal},
            );
            const transcript = result.text.trim();
            if (!transcript) {
                throw new Error("Nem sikerült felismerni a beszédet. Próbáld meg újra, vagy írd be a szöveget.");
            }
            setManualText((current) => appendTranscript(current, transcript));
            setDictationMessage("A leirat bekerült a munka leírásába; ellenőrizd és szerkeszd, ha szükséges.");
        } catch (err) {
            if (abortController.signal.aborted) return;
            setDictationError(err instanceof ApiError || err instanceof Error
                ? err.message : "A hang átírása sikertelen. Próbáld újra, vagy írd be a szöveget.");
        } finally {
            transcriptionAbortRef.current = null;
            if (mountedRef.current) setDictationStatus("IDLE");
        }
    }

    async function startDictation() {
        setDictationError(null);
        setDictationMessage(null);
        if (!navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === "undefined") {
            setDictationError("Ez a böngésző nem támogatja a hangfelvételt. Írd be a munka leírását.");
            return;
        }

        setDictationStatus("REQUESTING");
        let stream: MediaStream;
        try {
            stream = await navigator.mediaDevices.getUserMedia({audio: true});
        } catch (err) {
            const name = err instanceof DOMException ? err.name : "";
            setDictationStatus("IDLE");
            setDictationError(name === "NotAllowedError" || name === "SecurityError"
                ? "A mikrofon használata nem engedélyezett. Engedélyezd a mikrofont, vagy írd be a szöveget."
                : name === "NotFoundError"
                    ? "Nem található mikrofon. Írd be a munka leírását."
                    : "A mikrofon nem indítható el. Ellenőrizd az engedélyeket, vagy írd be a szöveget.");
            return;
        }
        if (!mountedRef.current) {
            stream.getTracks().forEach((track) => track.stop());
            return;
        }

        recordingStreamRef.current = stream;
        recordingChunksRef.current = [];
        try {
            const mimeType = ["audio/webm;codecs=opus", "audio/mp4"]
                .find((candidate) => MediaRecorder.isTypeSupported(candidate));
            const recorder = new MediaRecorder(stream, mimeType ? {mimeType} : undefined);
            recorderRef.current = recorder;
            recorder.ondataavailable = (event) => {
                if (event.data.size > 0) recordingChunksRef.current.push(event.data);
            };
            recorder.onerror = () => {
                if (recordingTimeoutRef.current !== null) {
                    window.clearTimeout(recordingTimeoutRef.current);
                    recordingTimeoutRef.current = null;
                }
                recorder.onstop = null;
                recordingChunksRef.current = [];
                recordingStreamRef.current?.getTracks().forEach((track) => track.stop());
                recordingStreamRef.current = null;
                recorderRef.current = null;
                setDictationStatus("IDLE");
                setDictationError("A hangfelvétel megszakadt. Próbáld újra, vagy írd be a szöveget.");
            };
            recorder.onstop = () => {
                if (recordingTimeoutRef.current !== null) {
                    window.clearTimeout(recordingTimeoutRef.current);
                    recordingTimeoutRef.current = null;
                }
                const chunks = recordingChunksRef.current;
                recordingChunksRef.current = [];
                recordingStreamRef.current?.getTracks().forEach((track) => track.stop());
                recordingStreamRef.current = null;
                recorderRef.current = null;
                const type = recorder.mimeType || chunks.find((chunk) => chunk.type)?.type || "audio/webm";
                void transcribeRecording(new Blob(chunks, {type}));
            };
            recorder.start();
            setDictationStatus("RECORDING");
            recordingTimeoutRef.current = window.setTimeout(() => {
                if (recorder.state !== "inactive") {
                    setDictationMessage("Elérted a 2 perces felvételi korlátot; az átírás elindult.");
                    stopDictation();
                }
            }, MAX_DICTATION_DURATION_MS);
        } catch {
            stream.getTracks().forEach((track) => track.stop());
            recordingStreamRef.current = null;
            recorderRef.current = null;
            setDictationStatus("IDLE");
            setDictationError("A hangfelvétel nem indítható el. Írd be a munka leírását.");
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
                        <Button
                            onClick={() => setShowManualForm((open) => !open)}
                            disabled={dictationStatus !== "IDLE"}
                            className="w-full sm:w-auto"
                        >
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
                        <div className="space-y-2">
                            <div className="flex flex-wrap items-center gap-3">
                                <Button
                                    type="button"
                                    variant="secondary"
                                    disabled={dictationStatus === "REQUESTING"
                                        || dictationStatus === "TRANSCRIBING" || creatingManual}
                                    aria-pressed={dictationStatus === "RECORDING"}
                                    onClick={dictationStatus === "RECORDING" ? stopDictation : () => void startDictation()}
                                >
                                    <svg aria-hidden="true" viewBox="0 0 24 24" fill="none"
                                         stroke="currentColor" strokeWidth="1.8" className="mr-2 h-4 w-4">
                                        <rect x="8" y="3" width="8" height="12" rx="4"/>
                                        <path d="M5 11a7 7 0 0 0 14 0M12 18v3m-4 0h8"/>
                                    </svg>
                                    {dictationStatus === "RECORDING"
                                        ? "Diktálás leállítása"
                                        : dictationStatus === "REQUESTING"
                                            ? "Mikrofon indítása…"
                                            : dictationStatus === "TRANSCRIBING"
                                                ? "Átírás folyamatban…"
                                                : "Diktálás indítása"}
                                </Button>
                                {dictationStatus === "RECORDING" && (
                                    <span role="status" className="text-sm font-medium text-rose-700">
                                        Felvétel folyamatban
                                    </span>
                                )}
                            </div>
                            <p className="text-xs text-slate-500">
                                Legfeljebb 2 percet rögzíthetsz egyszerre.
                            </p>
                            {dictationMessage && (
                                <p role="status" className="text-sm text-emerald-700">{dictationMessage}</p>
                            )}
                            {dictationError && (
                                <p role="alert" className="text-sm text-rose-700">{dictationError}</p>
                            )}
                        </div>
                        {manualError && <p role="alert" className="text-sm text-rose-700">{manualError}</p>}
                        <div className="flex justify-end gap-2">
                            <Button type="button" variant="secondary"
                                    disabled={dictationStatus !== "IDLE"}
                                    onClick={() => setShowManualForm(false)}>Mégse</Button>
                            <Button type="submit"
                                    disabled={creatingManual || dictationStatus !== "IDLE" || !manualText.trim()}>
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
