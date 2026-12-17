import {Button} from "@/components/ui/Button";
import {QuoteSummary} from "@/components/emails/QuoteSummary";
import type {CalculationStatus} from "@/lib/types";

export type DraftAction = "analyze" | "save" | "preview" | "finalize" | null;

type Props = {
    draftId: number | null;
    lineItemCount: number;
    hasOpenClarifications: boolean;
    hasPendingAiRecommendations: boolean;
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
    const hasSendBlockers = hasOpenClarifications || hasPendingAiRecommendations;

    return (
        <div id="draft-actions"
             className="sticky bottom-3 z-10 scroll-mt-24 rounded-2xl border border-slate-200 bg-white p-3 shadow-lg shadow-slate-900/[0.06] sm:p-4">
            <div className="flex flex-col gap-3 lg:flex-row lg:items-center lg:justify-between">
                <div className="flex min-w-0 flex-wrap items-center gap-x-4 gap-y-1">
                    {draftId && <QuoteSummary
                        netTotal={total}
                        estimate={calculationStatus !== "VALID" && total !== null}
                        taxRegime={taxRegime}
                        vatRate={vatRate}
                        vatAmount={vatAmount}
                        grossTotal={grossTotal}
                        taxConfigurationValid={taxConfigurationValid}
                    />}
                    {(isDirty || saveSuccess) && (
                        <div className="min-w-0">
                            {isDirty ? (
                                <p role="status" className="flex items-center gap-2 text-xs font-medium text-amber-800">
                                    <span className="h-2 w-2 shrink-0 rounded-full bg-amber-500"/>
                                    Nem mentett módosítások
                                </p>
                            ) : (
                                <p role="status" className="text-xs font-medium text-emerald-700">{saveSuccess}</p>
                            )}
                        </div>
                    )}
                    {hasSendBlockers && (
                        <p role="status" className="text-xs font-medium text-amber-800">
                            {hasOpenClarifications && hasPendingAiRecommendations
                                ? "Pontosítások és AI-javaslatok rendezése szükséges a küldéshez."
                                : hasOpenClarifications
                                    ? "Válaszolj a nyitott pontosításokra a küldéshez."
                                    : "Rendezd az AI-javaslatokat a küldéshez."}
                        </p>
                    )}
                </div>
                <div
                    className="flex min-w-0 flex-col gap-2 sm:flex-row sm:items-center sm:justify-between lg:justify-end">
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
                            {busyAction === "preview" ? "PDF készül…" : "PDF-előnézet"}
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
                                ? "Küldés…"
                                : quoteEmailSent ? "Elküldve" : "Küldés e-mailben"}
                        </Button>
                    </div>
                </div>
            </div>
        </div>
    );
}
