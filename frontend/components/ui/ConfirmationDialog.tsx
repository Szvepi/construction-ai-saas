"use client";

import {useEffect, useRef} from "react";
import type {ReactNode} from "react";
import {Button} from "@/components/ui/Button";

type Props = {
    title: string;
    description: string;
    confirmLabel: string;
    onCancel: () => void;
    onConfirm: () => void;
    cancelLabel?: string;
    confirmVariant?: "primary" | "danger";
    busy?: boolean;
    busyLabel?: string;
    additionalAction?: {
        label: string;
        onClick: () => void;
        busy?: boolean;
        busyLabel?: string;
    };
    children?: ReactNode;
};

export function ConfirmationDialog({
    title,
    description,
    confirmLabel,
    onCancel,
    onConfirm,
    cancelLabel = "Mégse",
    confirmVariant = "primary",
    busy = false,
    busyLabel,
    additionalAction,
    children,
}: Props) {
    const dialogRef = useRef<HTMLElement>(null);
    const onCancelRef = useRef(onCancel);
    const busyRef = useRef(busy);
    onCancelRef.current = onCancel;
    busyRef.current = busy;

    useEffect(() => {
        const previouslyFocused = document.activeElement instanceof HTMLElement ? document.activeElement : null;
        dialogRef.current?.querySelector<HTMLButtonElement>("button:not([disabled])")?.focus();

        function handleKeyDown(event: KeyboardEvent) {
            if (event.key === "Escape") {
                if (!busyRef.current) {
                    event.preventDefault();
                    onCancelRef.current();
                }
                return;
            }
            if (event.key !== "Tab" || !dialogRef.current) return;
            const focusable = Array.from(dialogRef.current.querySelectorAll<HTMLElement>(
                'button:not([disabled]), a[href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])',
            ));
            if (focusable.length === 0) return;
            const first = focusable[0];
            const last = focusable[focusable.length - 1];
            if (event.shiftKey && document.activeElement === first) {
                event.preventDefault();
                last.focus();
            } else if (!event.shiftKey && document.activeElement === last) {
                event.preventDefault();
                first.focus();
            }
        }

        document.addEventListener("keydown", handleKeyDown);
        return () => {
            document.removeEventListener("keydown", handleKeyDown);
            previouslyFocused?.focus();
        };
    }, []);

    return (
        <div className="fixed inset-0 z-50 flex items-end justify-center bg-slate-950/50 p-0 sm:items-center sm:p-4">
            <section
                ref={dialogRef}
                role="alertdialog"
                aria-modal="true"
                aria-labelledby="confirmation-dialog-title"
                aria-describedby="confirmation-dialog-description"
                className="max-h-[90vh] w-full overflow-y-auto rounded-t-2xl bg-white p-5 shadow-2xl sm:max-w-lg sm:rounded-2xl sm:p-6"
            >
                <h2 id="confirmation-dialog-title" className="text-lg font-semibold text-slate-950">
                    {title}
                </h2>
                <p id="confirmation-dialog-description" className="mt-2 text-sm leading-6 text-slate-600">
                    {description}
                </p>
                {children}
                <div className={`mt-6 flex gap-2 sm:flex-row sm:justify-end ${additionalAction ? "flex-col" : "flex-col-reverse"}`}>
                    {additionalAction && (
                        <Button
                            type="button"
                            disabled={busy}
                            onClick={additionalAction.onClick}
                        >
                            {additionalAction.busy
                                ? additionalAction.busyLabel ?? additionalAction.label
                                : additionalAction.label}
                        </Button>
                    )}
                    <Button type="button" variant="secondary" disabled={busy} onClick={onCancel}>
                        {cancelLabel}
                    </Button>
                    <Button
                        type="button"
                        variant={confirmVariant}
                        disabled={busy}
                        onClick={onConfirm}
                    >
                        {busy && !additionalAction?.busy ? busyLabel ?? confirmLabel : confirmLabel}
                    </Button>
                </div>
            </section>
        </div>
    );
}
