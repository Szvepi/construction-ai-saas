"use client";

import {useEffect, useState} from "react";
import type {EmailDetail, UpdateManualRequestTextResponse} from "@/lib/types";
import {ApiError, apiFetch} from "@/lib/api";
import {getSenderInitial} from "@/lib/email";

type Props = {
    email: EmailDetail;
    onDirtyChange?: (dirty: boolean) => void;
    onRegisterSave?: (save: (() => Promise<boolean>) | null) => void;
    onSourceTextSaved?: () => void;
};

const CATEGORY_LABELS: Record<EmailDetail["category"], string> = {
    QUOTE_REQUEST: "Ajánlatkérés",
    CLASSIFICATION_REVIEW: "Besorolás ellenőrzése",
    OTHER: "Egyéb",
    SPAM: "Spam",
    UNCLASSIFIED: "Nincs végleges besorolás",
};

function formatDate(value: string): string {
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) return "";
    return new Intl.DateTimeFormat("hu-HU", {
        year: "numeric",
        month: "long",
        day: "numeric",
        hour: "2-digit",
        minute: "2-digit",
    }).format(date);
}

export function EmailSourcePanel({email, onDirtyChange, onRegisterSave, onSourceTextSaved}: Props) {
    const [bodyText, setBodyText] = useState(email.bodyText);
    const [savedBodyText, setSavedBodyText] = useState(email.bodyText);
    const [editing, setEditing] = useState(false);
    const [saving, setSaving] = useState(false);
    const [error, setError] = useState<string | null>(null);
    const [saveSuccess, setSaveSuccess] = useState<string | null>(null);
    const isDirty = bodyText !== savedBodyText;

    useEffect(() => {
        setBodyText(email.bodyText);
        setSavedBodyText(email.bodyText);
        setEditing(false);
        setError(null);
        setSaveSuccess(null);
    }, [email.id, email.bodyText]);

    useEffect(() => {
        onDirtyChange?.(email.source === "MANUAL" && isDirty);
    }, [email.source, isDirty, onDirtyChange]);

    async function saveRequestText(): Promise<boolean> {
        if (email.source !== "MANUAL" || !isDirty || saving) return !isDirty;
        if (!bodyText.trim()) {
            setError("Az ajánlatkészítés szövege nem lehet üres.");
            return false;
        }

        setSaving(true);
        setError(null);
        setSaveSuccess(null);
        try {
            const result = await apiFetch<UpdateManualRequestTextResponse>(
                `/api/emails/${email.id}/request-text`,
                {method: "PATCH", body: {bodyText}},
            );
            setBodyText(result.bodyText);
            setSavedBodyText(result.bodyText);
            setEditing(false);
            setSaveSuccess("A szöveg mentésre került.");
            onSourceTextSaved?.();
            return true;
        } catch (err) {
            setError(err instanceof ApiError ? err.message : "A szöveg mentése sikertelen.");
            return false;
        } finally {
            setSaving(false);
        }
    }

    useEffect(() => {
        if (!onRegisterSave) return;
        onRegisterSave(saveRequestText);
        return () => onRegisterSave(null);
    });

    return (
        <section
            className="min-w-0 overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm shadow-slate-900/[0.02] xl:sticky xl:top-20 xl:flex xl:max-h-[calc(100vh-7rem)] xl:flex-col">
            <div className="shrink-0 border-b border-slate-100 p-5 sm:p-6">
                <div className="flex flex-wrap items-center justify-between gap-3">
                    <span
                        className="inline-flex rounded-full border border-blue-100 bg-blue-50 px-2.5 py-1 text-xs font-semibold text-blue-700">
                        {CATEGORY_LABELS[email.category]}
                    </span>
                    <time className="text-xs text-slate-500" dateTime={email.receivedAt}>
                        {formatDate(email.receivedAt)}
                    </time>
                </div>
                <h1 className="mt-4 break-words text-xl font-semibold tracking-tight text-slate-900 sm:text-2xl">
                    {email.subject || "(nincs tárgy)"}
                </h1>
                <div className="mt-4 flex min-w-0 items-center gap-3">
                    <div
                        className="flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-brand-50 text-sm font-bold text-brand-700">
                        {getSenderInitial(email.customerEmail ?? email.fromAddress)}
                    </div>
                    <div className="min-w-0">
                        <p className="truncate text-sm font-semibold text-slate-900">
                            {email.customerEmail ?? email.fromAddress ?? "Ismeretlen feladó"}
                        </p>
                        <p className="text-xs text-slate-500">
                            {email.source === "GMAIL" ? "Eredeti e-mail" : "Kézzel rögzített kérés"}
                        </p>
                    </div>
                </div>
            </div>
            <div className="p-5 sm:p-6 xl:min-h-0 xl:flex-1 xl:overflow-y-auto xl:overscroll-contain">
                <div className="flex items-center justify-between gap-2">
                    <h2 className="text-xs font-semibold uppercase tracking-wide text-slate-500">
                        {email.source === "GMAIL" ? "Levél tartalma" : "Ajánlatkészítés szövege"}
                    </h2>
                    {email.source === "MANUAL" && !editing && (
                        <button
                            type="button"
                            aria-label="Ajánlatkészítés szövegének szerkesztése"
                            title="Szerkesztés"
                            disabled={saving}
                            onClick={() => {
                                setBodyText(savedBodyText);
                                setEditing(true);
                                setError(null);
                                setSaveSuccess(null);
                            }}
                            className="rounded-lg p-2 text-slate-400 transition hover:bg-slate-100 hover:text-slate-700 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-500 disabled:opacity-50"
                        >
                            <svg aria-hidden="true" viewBox="0 0 24 24" fill="none"
                                 stroke="currentColor" strokeWidth="1.8" strokeLinecap="round"
                                 strokeLinejoin="round" className="h-5 w-5">
                                <path d="m4 20 4.5-1L20 7.5 16.5 4 5 15.5 4 20Z"/>
                                <path d="m14.5 6 3.5 3.5"/>
                                <path d="M4 20h4"/>
                            </svg>
                        </button>
                    )}
                </div>
                {email.source === "MANUAL" && editing ? (
                    <div className="mt-3">
                        <textarea
                            value={bodyText}
                            onChange={(event) => setBodyText(event.target.value)}
                            maxLength={50_000}
                            rows={12}
                            aria-label="Ajánlatkészítés szövege"
                            className="w-full resize-y rounded-xl border border-slate-300 px-3 py-2 text-sm leading-6 text-slate-700 shadow-sm focus:border-brand-500 focus:outline-none focus:ring-2 focus:ring-brand-100"
                        />
                        <p className="mt-1 text-right text-xs text-slate-500">
                            {bodyText.length.toLocaleString("hu-HU")} / 50 000 karakter
                        </p>
                        <div className="mt-3 flex flex-wrap gap-2">
                            <button
                                type="button"
                                onClick={() => void saveRequestText()}
                                disabled={saving || !isDirty || !bodyText.trim()}
                                className="rounded-lg bg-brand-700 px-3 py-2 text-sm font-semibold text-white hover:bg-brand-800 disabled:cursor-not-allowed disabled:opacity-50"
                            >
                                {saving ? "Mentés…" : "Mentés"}
                            </button>
                            <button
                                type="button"
                                onClick={() => {
                                    setBodyText(savedBodyText);
                                    setEditing(false);
                                    setError(null);
                                }}
                                disabled={saving}
                                className="rounded-lg border border-slate-200 px-3 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 disabled:opacity-50"
                            >
                                Mégse
                            </button>
                        </div>
                    </div>
                ) : (
                    <div className="mt-3 max-h-[min(68vh,800px)] overflow-y-auto overscroll-contain xl:max-h-none xl:overflow-visible">
                        <pre className="max-w-full whitespace-pre-wrap break-words font-sans text-sm leading-6 text-slate-700 [overflow-wrap:anywhere]">
                            {bodyText || "A levél nem tartalmaz megjeleníthető szöveget."}
                        </pre>
                    </div>
                )}
                {error && <p role="alert" className="mt-3 text-sm text-rose-700">{error}</p>}
                {saveSuccess && <p role="status" className="mt-3 text-sm text-emerald-700">{saveSuccess}</p>}
            </div>
        </section>
    );
}
