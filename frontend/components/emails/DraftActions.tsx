import {Button} from "@/components/ui/Button";
import {QuoteSummary} from "@/components/emails/QuoteSummary";
import type {CalculationStatus} from "@/lib/types";

export type DraftAction = "analyze" | "save" | "preview" | "finalize" | null;

type Props = {
    draftId: number | null;
    lineItemCount: number;
    hasOpenClarifications: boolean;
    hasPendingAiRecommendations: boolean;
    previewReviewed: boolean;
    busyAction: DraftAction;
    isDirty: boolean;
    quoteEmailSent: boolean;
    saveSuccess: string | null;
    total: number | null;
    calculationStatus: CalculationStatus | null;
    taxRegime: "AAM" | "VAT_REGISTERED" | "REVERSE_CHARGE_UNSUPPORTED";
    vatRate: number | null;
    vatAmount: number | null;
    grossTotal: number | null;
    taxConfigurationValid: boolean;
    onSave: () => void;
    onPreview: () => void;
    onSendQuoteEmail: () => void;
};

export function DraftActions({
                                 draftId,
                                 lineItemCount,
                                 hasOpenClarifications,
                                 hasPendingAiRecommendations,
                                 previewReviewed,
                                 busyAction,
                                 isDirty,
                                 quoteEmailSent,
                                 saveSuccess,
                                 total,
                                 calculationStatus,
                                 taxRegime,
                                 vatRate,
                                 vatAmount,
                                 grossTotal,
                                 taxConfigurationValid,
                                 onSave,
                                 onPreview,
                                 onSendQuoteEmail,
                             }: Props) {
    const busy = busyAction !== null;

    return (
        <div id="draft-actions"
             className="sticky bottom-3 z-10 scroll-mt-24 rounded-2xl border border-slate-200 bg-white p-4 shadow-lg shadow-slate-900/[0.06] sm:p-5">
            <div className="flex flex-col gap-4 xl:flex-row xl:items-center xl:justify-between">
                {!quoteEmailSent && (
                    <p role="status" className="text-xs text-slate-600">
                        {previewReviewed
                            ? "A PDF-előnézetet megtekintetted."
                            : "A PDF-előnézet opcionális, még nem tekintetted át. Küldéskor az aktuális ajánlatból készül a PDF."}
                    </p>
                )}
                {hasOpenClarifications && (
                    <p role="status" className="text-sm font-medium text-amber-800">
                        A nyitott pontosítások megválaszolása vagy a helyszíni felmérés után készíthető elő az ajánlat.
                    </p>
                )}
                {hasPendingAiRecommendations && (
                    <p role="status" className="text-sm font-medium text-amber-800">
                        Vedd fel vagy töröld az AI-javaslatokat az ajánlat elküldése előtt.
                    </p>
                )}
                {(isDirty || saveSuccess || !draftId) && (
                    <div className="min-w-0">
                        {isDirty ? (
                            <p role="status" className="flex items-center gap-2 text-sm font-medium text-amber-800">
                                <span className="h-2 w-2 shrink-0 rounded-full bg-amber-500"/>
                                Nem mentett módosítások
                            </p>
                        ) : saveSuccess ? (
                            <p role="status" className="text-sm font-medium text-emerald-700">{saveSuccess}</p>
                        ) : (
                            <p className="text-xs text-slate-500">
                                Elemzés után szerkesztheted az ajánlatot.
                            </p>
                        )}
                    </div>
                )}
                <div
                    className="flex min-w-0 flex-col gap-4 sm:flex-row sm:items-center sm:justify-between xl:justify-end">
                    {draftId && <QuoteSummary
                        netTotal={total}
                        estimate={calculationStatus !== "VALID" && total !== null}
                        taxRegime={taxRegime}
                        vatRate={vatRate}
                        vatAmount={vatAmount}
                        grossTotal={grossTotal}
                        taxConfigurationValid={taxConfigurationValid}
                        stale={isDirty}
                    />}
                    <div className="flex flex-wrap gap-2 sm:justify-end">
                        <Button onClick={onSave} disabled={!draftId || busy} className="w-full sm:w-auto">
                            {busyAction === "save" ? "Mentés…" : "Mentés"}
                        </Button>
                        <Button
                            id="pdf-preview-button"
                            variant="secondary"
                            onClick={onPreview}
                            disabled={!draftId || lineItemCount === 0 || busy || !taxConfigurationValid
                                || hasOpenClarifications || hasPendingAiRecommendations}
                            className="w-full sm:w-auto"
                        >
                            {busyAction === "preview" ? "PDF-előnézet készül…" : "PDF-előnézet"}
                        </Button>
                        <Button
                            id="quote-email-send-button"
                            variant="secondary"
                            onClick={onSendQuoteEmail}
                            disabled={!draftId || busy || quoteEmailSent || !taxConfigurationValid
                                || hasOpenClarifications || hasPendingAiRecommendations}
                            className="w-full sm:w-auto"
                        >
                            {busyAction === "finalize"
                                ? "E-mail küldése…"
                                : quoteEmailSent ? "Az ajánlat e-mailben elküldve" : "Ajánlat küldése e-mailben"}
                        </Button>
                    </div>
                </div>
            </div>
        </div>
    );
}
