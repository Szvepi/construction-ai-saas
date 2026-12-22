import {useState} from "react";
import {Button} from "@/components/ui/Button";
import {parameterLabel} from "@/lib/quoteParameters";
import type {
    ClarificationAction,
    CoverageStatus,
    CoverageWarning,
    CoverageWorkItem,
    DraftLineItem,
    DraftQuoteSnapshot,
    SettlementMode,
} from "@/lib/types";

type SnapshotLine = DraftQuoteSnapshot["lineItems"][number];
type Clarification = DraftQuoteSnapshot["workItems"][number]["clarificationQuestions"][number];

type Props = {
    item: DraftLineItem;
    line: SnapshotLine | undefined;
    lineIndex: number;
    allLineItems: DraftLineItem[];
    quoteSnapshot: DraftQuoteSnapshot | null;
    coverageItem: CoverageWorkItem | undefined;
    warnings: CoverageWarning[];
    settlementModeOverride: SettlementMode | undefined;
    busy: boolean;
    onSetWorkDecision: (workId: string, status: CoverageStatus, lineItemId?: string) => void;
    onApproveEstimate: (workId: string) => void;
    onAcknowledgeWarning: (warningId: string, acknowledged: boolean) => void;
    onUpdateParameter: (lineIndex: number, parameterIndex: number, value: string) => void;
    onUpdateSettlementMode: (workId: string, mode: SettlementMode, warningId: string) => void;
    onResolveClarification: (clarificationId: string, action: ClarificationAction, value?: number) => void;
};

type ClarificationInputState = { value: string; touched: boolean };

const UNIT_LABELS: Record<string, string> = {
    MILLIMETER: "mm",
    CENTIMETER: "cm",
    METER: "m",
    SQUARE_METER: "m²",
    CUBIC_METER: "m³",
    LITER: "l",
    SQUARE_METER_PER_LITER: "m²/l",
    EACH: "db",
    PERCENT: "%",
    SCALAR: "egység",
    KILOGRAM: "kg",
    HOUR: "óra",
};

function formatQuantity(value: number, unit: string): string {
    const displayUnit = UNIT_LABELS[unit] ?? unit;
    return `${new Intl.NumberFormat("hu-HU", {maximumFractionDigits: 2}).format(value)} ${displayUnit}`;
}

function settlementModeFromValue(value: string): SettlementMode | null {
    switch (value) {
        case "MATERIAL_AND_LABOR":
        case "LABOR_ONLY":
        case "CUSTOMER_SUPPLIED_MATERIAL":
            return value;
        default:
            return null;
    }
}

export function QuoteLineReview({
                                    item,
                                    line,
                                    lineIndex,
                                    allLineItems,
                                    quoteSnapshot,
                                    coverageItem,
                                    warnings,
                                    settlementModeOverride,
                                    busy,
                                    onSetWorkDecision,
                                    onApproveEstimate,
                                    onAcknowledgeWarning,
                                    onUpdateParameter,
                                    onUpdateSettlementMode,
                                    onResolveClarification,
                                }: Props) {
    const [clarificationValues, setClarificationValues] = useState<Record<string, ClarificationInputState>>({});
    const snapshot = quoteSnapshot;
    if (!line || !snapshot) return null;

    const work = snapshot.workItems.find((candidate) => candidate.workId === line.workId);
    if (!work) return null;

    const parameters = item.calculationParameters ?? [];
    const questions: Clarification[] = work.clarificationQuestions.filter((question) =>
        question.lineItemId === line.lineItemId);
    const warningsForLine = warnings.filter((warning) =>
        line.calculationPlan?.reviewReasons.includes(warning.text)
        || (warning.text.includes("0 Ft") && line.chargeable && line.catalogItem?.netSellingUnitPrice === 0));
    const settlementWarning = warningsForLine.find((warning) =>
        warning.text.startsWith("Az elszámolási mód AI-javaslatát"));
    const primaryLineItem = allLineItems.find((candidate) =>
        snapshot.lineItems.some((snapshotLine) =>
            snapshotLine.lineItemId === candidate.lineItemId && snapshotLine.workId === work.workId));
    const isPrimaryLineForWork = primaryLineItem?.lineItemId === line.lineItemId;
    const firstEstimateLine = allLineItems.find((candidate) =>
        snapshot.lineItems.some((snapshotLine) =>
            snapshotLine.lineItemId === candidate.lineItemId && snapshotLine.workId === work.workId
            && snapshotLine.calculationResult.status === "ESTIMATE"));
    const isEstimateLine = firstEstimateLine?.lineItemId === line.lineItemId;
    const autoApprovedManualLine = !coverageItem && item.userOverrideLine
        && line.calculationResult.status === "VALID";
    const workStatus = coverageItem?.status ?? (autoApprovedManualLine ? "INCLUDED" : "NEEDS_REVIEW");
    const linkedLineIds = [
        coverageItem?.linkedLineItemId,
        ...(coverageItem?.linkedLineItemIds ?? []),
    ].filter((lineId): lineId is string => lineId !== null && lineId !== undefined);
    const canConfirmWork = isPrimaryLineForWork
        && linkedLineIds.includes(line.lineItemId)
        && (work.recognitionStatus === "MAPPED" || work.recognitionStatus === "NEEDS_REVIEW")
        && line.calculationResult.status === "VALID"
        && (workStatus === "NEEDS_REVIEW" || (workStatus === "INCLUDED" && !coverageItem?.userConfirmed));
    const showOriginalRequest = work.originalRequest.trim().toLocaleLowerCase("hu-HU")
        !== item.name.trim().toLocaleLowerCase("hu-HU")
        && work.originalRequest.trim().toLocaleLowerCase("hu-HU")
        !== line.explanation?.trim().toLocaleLowerCase("hu-HU");
    const workExplanation = work.explanation?.trim() ?? "";
    const showWorkExplanation = workExplanation.length > 0
        && workExplanation !== work.originalRequest.trim()
        && workExplanation !== line.explanation?.trim();
    const statusLabel = workStatus === "INCLUDED"
        ? coverageItem?.userConfirmed || autoApprovedManualLine ? "Jóváhagyva" : "Ellenőrzésre vár"
        : workStatus === "EXCLUDED" ? "Kihagyva"
            : line.calculationResult.status === "ESTIMATE" ? "Becslés ellenőrizendő"
                : workStatus === "MISSING" ? "Hiányzó adat" : "Jóváhagyásra vár";
    const statusClassName = workStatus === "EXCLUDED"
        ? "bg-slate-100 text-slate-700"
        : workStatus === "INCLUDED" && (coverageItem?.userConfirmed || autoApprovedManualLine)
            ? "bg-emerald-50 text-emerald-800"
            : "bg-amber-100 text-amber-900";
    const isApproved = workStatus === "INCLUDED"
        && Boolean(coverageItem?.userConfirmed || autoApprovedManualLine);
    const calculationIssues = Array.from(new Set([
        ...line.calculationResult.issues.map((issue) => issue.message),
        ...(line.calculationPlan?.reviewReasons ?? []).filter((reason) =>
            !warningsForLine.some((warning) => warning.text === reason)),
        ...line.assumptions.map((assumption) => `Ellenőrizendő feltételezés: ${assumption}`),
    ].filter((detail) => detail.trim().length > 0)));

    return (
        <details open={!isApproved} className="mt-3 rounded-lg border border-slate-200 bg-slate-50 p-3">
            <summary className="cursor-pointer text-sm font-medium text-slate-800">
                <span>Munka leírása és értelmezése</span>
                <span className={`ml-2 inline-flex rounded-full px-2.5 py-1 text-xs font-semibold ${statusClassName}`}>
                    {statusLabel}
                </span>
            </summary>
            <div className="mt-3">
                {(showOriginalRequest || showWorkExplanation) && (
                    <div className="mb-3 rounded-md border border-slate-200 bg-white p-3">
                        {showOriginalRequest && (
                            <p className="line-clamp-2 text-sm text-slate-700">{work.originalRequest}</p>
                        )}
                        {showWorkExplanation && (
                            <p className="mt-1 text-sm text-slate-600">{workExplanation}</p>
                        )}
                    </div>
                )}
                <details className="mt-3 rounded-md border border-slate-200 bg-white p-3">
                    <summary className="cursor-pointer text-sm font-medium text-slate-800">
                        Számítás részletei · {line.requiredQuantity
                        ? formatQuantity(line.requiredQuantity.value, line.requiredQuantity.unit)
                        : "mennyiség még nem számítható"}
                    </summary>
                    <div className="mt-3">
                        {line.assumptions.length > 0 && (
                            <ul className="list-inside list-disc space-y-1 text-sm text-amber-950">
                                {line.assumptions.map((assumption, index) => (
                                    <li key={`${line.lineItemId}-assumption-${index}`}>{assumption}</li>
                                ))}
                            </ul>
                        )}
                        {parameters.length > 0 && (
                            <div className="mt-2 grid gap-3 sm:grid-cols-2">
                                {parameters.map((parameter, parameterIndex) => (
                                    <label key={parameter.id} className="text-xs font-medium text-slate-700">
                                        {parameterLabel(parameter.id)} ({parameter.unit})
                                        <input
                                            aria-label={`${parameterLabel(parameter.id)} ${item.name}`}
                                            type="number" min="0" step="any" value={parameter.value ?? ""}
                                            disabled={busy}
                                            onChange={(event) => onUpdateParameter(lineIndex, parameterIndex, event.target.value)}
                                            className="mt-1 w-full rounded-lg border border-slate-200 bg-white px-2.5 py-2 text-sm"
                                        />
                                        {parameter.rejected ? (
                                            <span className="mt-1 block font-normal text-rose-800">
                                            Elutasított feltételezés; adj meg tényleges értéket.
                                        </span>
                                        ) : parameter.source === "AI_ASSUMPTION" ? (
                                            <span className="mt-1 block font-normal text-amber-800">
                                            AI-becslés · töröld az értéket az elutasításhoz
                                        </span>
                                        ) : null}
                                    </label>
                                ))}
                            </div>
                        )}
                        {calculationIssues.length > 0 && (
                            <ul className="mt-3 list-disc space-y-1 pl-4 text-xs text-amber-900">
                                {calculationIssues.map((issue) => <li key={issue}>{issue}</li>)}
                            </ul>
                        )}
                    </div>
                </details>

                {settlementWarning && isPrimaryLineForWork && (
                    <details open={!settlementWarning.acknowledged}
                             className="mt-3 rounded-lg border border-amber-200 bg-amber-50 px-3 py-2">
                        <summary className="cursor-pointer text-sm font-medium text-amber-950">
                            {settlementWarning.acknowledged
                                ? "Elszámolási mód ellenőrizve"
                                : "Elszámolási mód ellenőrzése"}
                        </summary>
                        <p className="mt-2 text-xs text-amber-950">
                            Az AI nem tudta eldönteni; válaszd ki a megfelelő módot.
                        </p>
                        <label className="mt-2 block text-xs font-semibold text-amber-950">
                            Elszámolási mód
                            <select value={settlementModeOverride ?? line.settlementMode} disabled={busy}
                                    onChange={(event) => {
                                        const mode = settlementModeFromValue(event.target.value);
                                        if (mode) onUpdateSettlementMode(work.workId, mode, settlementWarning.warningId);
                                    }}
                                    className="mt-1 w-full rounded-lg border border-amber-300 bg-white px-2.5 py-2 text-sm font-normal text-slate-800">
                                <option value="MATERIAL_AND_LABOR">Anyag és munkadíj</option>
                                <option value="LABOR_ONLY">Csak munkadíj</option>
                                <option value="CUSTOMER_SUPPLIED_MATERIAL">Az ügyfél biztosítja az anyagot</option>
                            </select>
                        </label>
                        <Button type="button" variant={settlementWarning.acknowledged ? "ghost" : "secondary"}
                                disabled={busy} className="mt-2"
                                onClick={() => onAcknowledgeWarning(
                                    settlementWarning.warningId, !settlementWarning.acknowledged)}>
                            {settlementWarning.acknowledged ? "Visszavonás" : "Elfogadás"}
                        </Button>
                    </details>
                )}

                {warnings.filter((warning) => warning !== settlementWarning
                    && (line.calculationPlan?.reviewReasons.includes(warning.text)
                        || (warning.text.includes("0 Ft") && line.chargeable
                            && line.catalogItem?.netSellingUnitPrice === 0))).map((warning) => (
                    warning.acknowledged ? (
                        <details key={warning.warningId}
                                 className="mt-2 rounded-lg border border-emerald-200 bg-emerald-50 px-3 py-2">
                            <summary className="cursor-pointer text-xs font-medium text-emerald-800">
                                Figyelmeztetés ellenőrizve
                            </summary>
                            <p className="mt-2 text-sm text-slate-700">{warning.text}</p>
                            <Button type="button" variant="ghost" disabled={busy} className="mt-1"
                                    onClick={() => onAcknowledgeWarning(warning.warningId, false)}>
                                Ellenőrzés visszavonása
                            </Button>
                        </details>
                    ) : (
                        <div key={warning.warningId}
                             className="mt-2 flex flex-wrap items-center justify-between gap-2 rounded-lg border border-amber-200 bg-amber-50 px-3 py-2">
                            <p className="text-sm text-amber-950">{warning.text}</p>
                            <Button type="button" variant="secondary" disabled={busy}
                                    onClick={() => onAcknowledgeWarning(warning.warningId, true)}>
                                Ellenőriztem
                            </Button>
                        </div>
                    )
                ))}

                {questions.map((question) => renderClarification(question, snapshot, work.workId))}

                {(isPrimaryLineForWork || isEstimateLine) && workStatus !== "EXCLUDED" && (
                    <div className="mt-3 flex flex-wrap gap-2">
                        {(canConfirmWork || isEstimateLine) && (
                            <Button type="button" variant="secondary" disabled={busy}
                                    onClick={() => line.calculationResult.status === "ESTIMATE"
                                        ? onApproveEstimate(work.workId)
                                        : onSetWorkDecision(work.workId, "INCLUDED", line.lineItemId)}>
                                {line.calculationResult.status === "ESTIMATE" ? "Becslés jóváhagyása" : "Jóváhagyom"}
                            </Button>
                        )}
                        {isPrimaryLineForWork && (
                            <Button type="button" variant="ghost" disabled={busy}
                                    onClick={() => onSetWorkDecision(work.workId, "EXCLUDED")}>
                                Kihagyom
                            </Button>
                        )}
                        {isPrimaryLineForWork && workStatus === "INCLUDED" && coverageItem?.userConfirmed && (
                            <Button type="button" variant="ghost" disabled={busy}
                                    onClick={() => onSetWorkDecision(work.workId, "NEEDS_REVIEW")}>
                                Ellenőrzés újranyitása
                            </Button>
                        )}
                    </div>
                )}
                {isPrimaryLineForWork && workStatus === "EXCLUDED" && (
                    <Button type="button" variant="ghost" className="mt-2" disabled={busy}
                            onClick={() => onSetWorkDecision(work.workId, "NEEDS_REVIEW")}>
                        Döntés visszavonása
                    </Button>
                )}
            </div>
        </details>
    );

    function renderClarification(
        question: Clarification,
        currentSnapshot: DraftQuoteSnapshot,
        workId: string,
    ) {
        const matchingInputs = currentSnapshot.lineItems
            .filter((candidate) => candidate.workId === workId)
            .map((candidate) => ({
                line: candidate,
                input: allLineItems.find((lineItem) => lineItem.lineItemId === candidate.lineItemId)
                        ?.calculationParameters?.find((input) =>
                            input.id === question.parameterId && input.unit === question.unit)
                    ?? candidate.calculationPlan?.inputs.find((input) =>
                        input.id === question.parameterId && input.unit === question.unit),
            }))
            .filter((candidate) => candidate.input !== undefined);
        const hasConsistentEstimate = matchingInputs.length > 0
            && matchingInputs.every(({input}) => input?.source === "AI_ASSUMPTION"
                && input.value !== null && !input.approved)
            && new Set(matchingInputs.map(({input}) => input?.value)).size === 1;
        const suggestedEstimate = hasConsistentEstimate ? matchingInputs[0]?.input?.value ?? null : null;
        const savedValue = matchingInputs.find(({input}) => input?.value !== null)?.input?.value ?? null;
        const canAcceptEstimate = suggestedEstimate !== null && matchingInputs.every(({line: targetLine}) => {
            const pendingEstimates = targetLine.calculationPlan?.inputs.filter((input) =>
                input.source === "AI_ASSUMPTION" && (input.value === null || !input.approved)) ?? [];
            return targetLine.assumptions.length === 0 && pendingEstimates.length === 1;
        });
        const clarificationInput = clarificationValues[question.clarificationId];
        const value = clarificationInput?.touched
            ? clarificationInput.value
            : suggestedEstimate !== null ? String(suggestedEstimate)
                : savedValue === null ? "" : String(savedValue);
        const numericValue = value.trim() === "" ? null : Number(value);
        const acceptsEstimate = canAcceptEstimate
            && suggestedEstimate !== null && numericValue === suggestedEstimate;
        const answerUnchanged = question.status === "ANSWERED" && numericValue === savedValue;

        return (
            <details key={question.clarificationId} open={question.status === "OPEN"}
                     className={`mt-3 rounded-lg border p-3 ${
                         question.status === "OPEN" ? "border-sky-200 bg-sky-50/60"
                             : "border-slate-200 bg-slate-50"
                     }`}>
                <summary className="cursor-pointer text-sm font-medium text-slate-800">
                    {question.status === "OPEN" ? "Pontosítás szükséges"
                        : question.status === "ANSWERED" ? "Pontosítás megadva"
                            : "Helyszíni felmérés szükséges"}
                </summary>
                <p className="mt-2 text-sm text-slate-700">{question.question}</p>
                {workStatus !== "EXCLUDED" && (
                    <div className="mt-2 flex flex-wrap items-end gap-2">
                        <label className="min-w-40 flex-1 text-xs font-medium text-slate-600">
                            Érték ({question.unit})
                            <input type="number" min="0" step="any" value={value} disabled={busy}
                                   onChange={(event) => setClarificationValues((current) => ({
                                       ...current,
                                       [question.clarificationId]: {value: event.target.value, touched: true},
                                   }))}
                                   className="mt-1 w-full rounded-lg border border-slate-200 bg-white px-2.5 py-2 text-sm"/>
                        </label>
                        <Button type="button" variant="secondary"
                                disabled={busy || numericValue === null || !Number.isFinite(numericValue)
                                    || numericValue < 0 || answerUnchanged}
                                onClick={() => {
                                    if (numericValue === null) return;
                                    onResolveClarification(question.clarificationId,
                                        acceptsEstimate ? "ACCEPT_ESTIMATE" : "PROVIDE_VALUE", numericValue);
                                }}>
                            {acceptsEstimate ? "Becslés elfogadása"
                                : question.status === "ANSWERED" ? "Mentés" : "Érték mentése"}
                        </Button>
                        {question.status === "OPEN" && (
                            <Button type="button" variant="ghost" disabled={busy}
                                    onClick={() => onResolveClarification(question.clarificationId, "SITE_VISIT_REQUIRED")}>
                                Helyszíni felmérés szükséges
                            </Button>
                        )}
                    </div>
                )}
            </details>
        );
    }
}
