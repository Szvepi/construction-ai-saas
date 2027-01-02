import {useState} from "react";
import type {
    CatalogItemType,
    ClarificationAction,
    CoverageStatus,
    CoverageWarning,
    CoverageWorkItem,
    DraftLineItem,
    DraftQuoteSnapshot,
    SettlementMode,
} from "@/lib/types";
import {Button} from "@/components/ui/Button";
import {InfoIcon} from "@/components/ui/InfoIcon";
import {UnitSelect} from "@/components/ui/UnitSelect";
import {QuoteLineReview} from "@/components/emails/QuoteLineReview";

type Props = {
    lineItems: DraftLineItem[];
    quoteSnapshot: DraftQuoteSnapshot | null;
    coverageItems: CoverageWorkItem[];
    coverageWarnings: CoverageWarning[];
    settlementModeOverrides: Record<string, SettlementMode>;
    analysisFresh: boolean;
    busy: boolean;
    onUpdateQuantity: (index: number, value: string) => void;
    onUpdateUnitPrice: (index: number, value: string) => void;
    onUpdatePriceReason: (index: number, value: string) => void;
    onAddManualLine: (input: {
        name: string; quantity: number; unit: string; netUnitPrice: number;
        itemType: CatalogItemType; workId?: string; unmappedId?: string;
    }) => void;
    onDeleteAiRecommendation: (workId: string) => void;
    onUpdateManualLine: (lineItemId: string, input: {
        name: string; quantity: number; unit: string; netUnitPrice: number;
        itemType: CatalogItemType;
    }) => void;
    onDeleteLine: (lineItemId: string) => void;
    onSetWorkDecision: (workId: string, status: CoverageStatus, lineItemId?: string) => void;
    onApproveEstimate: (workId: string) => void;
    onAcknowledgeWarning: (warningId: string, acknowledged: boolean) => void;
    onUpdateParameter: (lineIndex: number, parameterIndex: number, value: string) => void;
    onUpdateSettlementMode: (workId: string, mode: SettlementMode) => void;
    onResolveClarification: (
        clarificationId: string, action: ClarificationAction, value?: number
    ) => void;
};

const inputClassName = "w-full rounded-lg border border-slate-200 bg-white px-2.5 py-2 text-sm text-slate-800 outline-none transition focus:border-brand-300 focus:ring-4 focus:ring-brand-500/10 disabled:bg-slate-50";

function formatCurrency(value: number | null): string {
    return value == null
        ? "Nincs még kiszámítva"
        : `${new Intl.NumberFormat("hu-HU", {maximumFractionDigits: 0}).format(value)} Ft`;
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

type WorkApprovalGroup = {
    workId: string;
    name: string;
    status: CoverageStatus;
    statusLabel: string;
    statusClassName: string;
    lineItemCount: number;
    lineNames: string[];
    primaryLineItemId: string;
    canApprove: boolean;
    estimateAvailable: boolean;
    userConfirmed: boolean;
};

function getWorkApprovalGroups(
    lineItems: DraftLineItem[],
    quoteSnapshot: DraftQuoteSnapshot | null,
    coverageItems: CoverageWorkItem[],
): WorkApprovalGroup[] {
    if (!quoteSnapshot) return [];

    return quoteSnapshot.workItems.flatMap((work) => {
        const snapshotLines = quoteSnapshot.lineItems.filter((line) => line.workId === work.workId);
        const relatedItems = lineItems.filter((item) =>
            item.lineItemId && snapshotLines.some((line) => line.lineItemId === item.lineItemId));
        const primaryItem = relatedItems[0];
        if (!primaryItem?.lineItemId) return [];

        const coverageItem = coverageItems.find((item) => item.workId === work.workId);
        const primarySnapshotLine = snapshotLines.find((line) => line.lineItemId === primaryItem.lineItemId);
        const autoApprovedManualLine = !coverageItem
            && primaryItem.userOverrideLine
            && primarySnapshotLine?.calculationResult.status === "VALID";
        const status = coverageItem?.status ?? (autoApprovedManualLine ? "INCLUDED" : "NEEDS_REVIEW");
        const userConfirmed = Boolean(coverageItem?.userConfirmed);
        const isApproved = userConfirmed || autoApprovedManualLine;
        const linkedLineIds = [
            coverageItem?.linkedLineItemId,
            ...(coverageItem?.linkedLineItemIds ?? []),
        ].filter((lineId): lineId is string => lineId !== null && lineId !== undefined);
        const hasManualQuantityOverride = (snapshotLine: DraftQuoteSnapshot["lineItems"][number]) => {
            const draftItem = lineItems.find((item) => item.lineItemId === snapshotLine.lineItemId);
            return snapshotLine.calculationResult.status !== "VALID"
                && snapshotLine.calculationResult.status !== "ESTIMATE"
                && snapshotLine.customerChargeQuantity == null
                && snapshotLine.catalogItemId != null
                && draftItem?.quantity != null
                && Number.isFinite(draftItem.quantity)
                && draftItem.quantity > 0;
        };
        const allRelatedLinesReady = snapshotLines.length > 0
            && snapshotLines.every((line) =>
                line.calculationResult.status === "VALID" || hasManualQuantityOverride(line));
        const hasManualQuantityResolution = snapshotLines.some(hasManualQuantityOverride);
        const canApprove = allRelatedLinesReady
            && (linkedLineIds.includes(primaryItem.lineItemId) || hasManualQuantityResolution)
            && (work.recognitionStatus === "MAPPED" || work.recognitionStatus === "NEEDS_REVIEW")
            && (status === "NEEDS_REVIEW" || (status === "INCLUDED" && !coverageItem?.userConfirmed));
        const estimateAvailable = snapshotLines.some((line) =>
            line.chargeable && line.calculationResult.status === "ESTIMATE");
        const statusLabel = status === "INCLUDED"
            ? isApproved ? "Jóváhagyva" : "Ellenőrzésre vár"
                : status === "EXCLUDED" ? "Kihagyva"
                    : estimateAvailable ? "Becslés ellenőrizendő"
                        : status === "MISSING" ? "Hiányzó adat" : "Jóváhagyásra vár";
        const statusClassName = status === "EXCLUDED"
            ? "bg-slate-100 text-slate-700"
            : isApproved
                ? "bg-emerald-50 text-emerald-800"
                : "bg-amber-100 text-amber-900";

        return [{
            workId: work.workId,
            name: coverageItem?.name ?? work.originalRequest,
            status,
            statusLabel,
            statusClassName,
            lineItemCount: relatedItems.length,
            lineNames: relatedItems.map((item) => item.name),
            primaryLineItemId: primaryItem.lineItemId,
            canApprove,
            estimateAvailable,
            userConfirmed,
        }];
    });
}

export function QuoteLineItemsEditor({
                                         lineItems,
                                         quoteSnapshot,
                                         coverageItems,
                                         coverageWarnings,
                                         settlementModeOverrides,
                                         analysisFresh,
                                         busy,
                                         onUpdateQuantity,
                                         onUpdateUnitPrice,
                                         onUpdatePriceReason,
                                         onAddManualLine,
                                         onDeleteAiRecommendation,
                                         onUpdateManualLine,
                                         onDeleteLine,
                                         onSetWorkDecision,
                                         onApproveEstimate,
                                         onAcknowledgeWarning,
                                         onUpdateParameter,
                                         onUpdateSettlementMode,
                                         onResolveClarification,
                                     }: Props) {
    const [manualName, setManualName] = useState("");
    const [manualQuantity, setManualQuantity] = useState("1");
    const [manualUnit, setManualUnit] = useState("db");
    const [manualPrice, setManualPrice] = useState("");
    const [manualType, setManualType] = useState<CatalogItemType>("OTHER");
    const [manualWorkId, setManualWorkId] = useState("");
    const [editingManual, setEditingManual] = useState<{
        id: string; name: string; quantity: string; unit: string; price: string; itemType: CatalogItemType;
    } | null>(null);
    const [manualLineDrafts, setManualLineDrafts] = useState<Record<string, {
        name: string; quantity: string; unit: string; price: string; itemType: CatalogItemType;
    }>>({});
    const aiRecommendations = quoteSnapshot?.workItems.filter((work) =>
        !work.explicitlyRequested && work.recognitionStatus === "NEEDS_REVIEW") ?? [];
    const displayedWorkIds = new Set(lineItems.flatMap((item) => {
        const line = quoteSnapshot?.lineItems.find((candidate) => candidate.lineItemId === item.lineItemId);
        return line ? [line.workId] : [];
    }));
    const workItemsNeedingManualLines = coverageItems.filter((work) => {
        const snapshotWork = quoteSnapshot?.workItems.find((candidate) => candidate.workId === work.workId);
        const hasUnmappedLines = (snapshotWork?.unmappedLines.length ?? 0) > 0;
        return (hasUnmappedLines || !displayedWorkIds.has(work.workId))
            && !(snapshotWork && !snapshotWork.explicitlyRequested
                && snapshotWork.recognitionStatus === "NEEDS_REVIEW");
    });
    const warningIdsShownWithLines = new Set(coverageWarnings.filter((warning) =>
        lineItems.some((item) => {
            const line = quoteSnapshot?.lineItems.find((candidate) =>
                candidate.lineItemId === item.lineItemId);
            return line?.calculationPlan?.reviewReasons.includes(warning.text)
                || (warning.text.includes("0 Ft") && line?.chargeable
                    && line.catalogItem?.netSellingUnitPrice === 0);
        }))
        .map((warning) => warning.warningId));
    const warningIdsShownWithUnassignedWorks = new Set(coverageWarnings.filter((warning) =>
        workItemsNeedingManualLines.some((work) =>
            quoteSnapshot?.lineItems.some((line) =>
                line.workId === work.workId && line.calculationPlan?.reviewReasons.includes(warning.text))))
        .map((warning) => warning.warningId));
    const standaloneWarnings = coverageWarnings.filter((warning) =>
        !warningIdsShownWithLines.has(warning.warningId)
        && !warningIdsShownWithUnassignedWorks.has(warning.warningId));
    const workApprovalGroups = getWorkApprovalGroups(lineItems, quoteSnapshot, coverageItems);

    function manualLineDraft(
        key: string,
        name: string,
        quantity: number | null = null,
        unit: string | null = null,
    ) {
        return manualLineDrafts[key] ?? {
            name,
            quantity: quantity == null ? "" : String(quantity),
            unit: unit ?? "",
            price: "",
            itemType: "OTHER" as CatalogItemType,
        };
    }

    function updateManualLineDraft(
        key: string,
        draft: { name: string; quantity: string; unit: string; price: string; itemType: CatalogItemType },
    ) {
        setManualLineDrafts((current) => ({...current, [key]: draft}));
    }

    return (
        <section
            id="quote-lines"
            className="scroll-mt-24 min-w-0 rounded-2xl border border-slate-200 bg-white p-5 shadow-sm shadow-slate-900/[0.02] sm:p-6">
            <div>
                <p className="text-xs font-semibold uppercase tracking-wide text-slate-500">Ajánlat részletei</p>
                <h2 className="mt-1 text-lg font-semibold text-slate-900">Ajánlati sorok árazása</h2>
                <p className="mt-1 text-xs text-slate-500">
                    Az egyedi ár csak erre az ajánlatra érvényes.
                </p>
            </div>

            {!analysisFresh && (
                <p role="status"
                   className="mt-4 rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-sm text-amber-900">
                    Az elemzés azóta módosult. A jóváhagyás előtt indíts újraelemzést.
                </p>
            )}

            {workApprovalGroups.length > 0 && (
                <div className="mt-5 space-y-3">
                    <div>
                        <h3 className="text-sm font-semibold text-slate-900">Munkák jóváhagyása</h3>
                        <p className="mt-1 text-sm text-slate-600">
                            A döntés a munka összes kapcsolódó ajánlati sorára érvényes.
                        </p>
                    </div>
                    {workApprovalGroups.map((group) => (
                        <article key={group.workId}
                                 className="rounded-xl border border-slate-200 bg-slate-50 p-4">
                            <div className="flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
                                <div className="min-w-0">
                                    <div className="flex flex-wrap items-center gap-2">
                                        <h4 className="font-semibold text-slate-900">{group.name}</h4>
                                        <span className={`rounded-full px-2.5 py-1 text-xs font-semibold ${group.statusClassName}`}>
                                            {group.statusLabel}
                                        </span>
                                    </div>
                                    <p className="mt-1 text-sm text-slate-600">
                                        {group.lineItemCount} kapcsolódó ajánlati tétel; a döntés mindegyikre érvényes.
                                    </p>
                                    <p className="mt-1 break-words text-xs text-slate-500">
                                        {group.lineNames.join(" · ")}
                                    </p>
                                </div>
                                <div className="flex shrink-0 flex-wrap gap-2">
                                    {group.status !== "EXCLUDED" && group.estimateAvailable && (
                                        <Button type="button" variant="secondary" disabled={busy}
                                                onClick={() => onApproveEstimate(group.workId)}>
                                            Becslés jóváhagyása
                                        </Button>
                                    )}
                                    {group.status !== "EXCLUDED" && !group.estimateAvailable && group.canApprove && (
                                        <Button type="button" variant="secondary" disabled={busy}
                                                onClick={() => onSetWorkDecision(
                                                    group.workId, "INCLUDED", group.primaryLineItemId)}>
                                            Munka jóváhagyása
                                        </Button>
                                    )}
                                    {group.status === "EXCLUDED" ? (
                                        <Button type="button" variant="ghost" disabled={busy}
                                                onClick={() => onSetWorkDecision(group.workId, "NEEDS_REVIEW")}>
                                            Döntés visszavonása
                                        </Button>
                                    ) : (
                                        <Button type="button" variant="ghost" disabled={busy}
                                                onClick={() => onSetWorkDecision(group.workId, "EXCLUDED")}>
                                            Kihagyom
                                        </Button>
                                    )}
                                    {group.status === "INCLUDED" && group.userConfirmed && (
                                        <Button type="button" variant="ghost" disabled={busy}
                                                onClick={() => onSetWorkDecision(group.workId, "NEEDS_REVIEW")}>
                                            Ellenőrzés újranyitása
                                        </Button>
                                    )}
                                </div>
                            </div>
                        </article>
                    ))}
                </div>
            )}

            {lineItems.length === 0 ? (
                <div className="mt-5 rounded-xl border border-dashed border-slate-300 px-4 py-10 text-center">
                    <p className="text-sm font-medium text-slate-700">Még nincs beárazott ajánlati sor.</p>
                    <p className="mt-1 text-sm text-slate-500">
                        A hiányzó katalógustétel vagy kalkulációs adat ellenőrzést igényel.
                    </p>
                </div>
            ) : (
                <div className="mt-5 space-y-4">
                    {lineItems.map((item, index) => {
                        const line = quoteSnapshot?.lineItems.find((candidate) =>
                            candidate.lineItemId === item.lineItemId);
                        const editingThisLine = editingManual?.id === item.lineItemId ? editingManual : null;

                        return (
                            <article
                                id={item.lineItemId ? `quote-line-${item.lineItemId}` : undefined}
                                key={item.lineItemId ?? index}
                                className="rounded-xl border border-slate-200 bg-white p-4">
                                <div className="flex flex-wrap items-start justify-between gap-3">
                                    <div className="min-w-0 flex-1">
                                        <p className="break-words text-base font-semibold text-slate-900">{item.name}</p>
                                    </div>
                                    <div className="flex shrink-0 items-center gap-1">
                                        {item.userOverrideLine && item.lineItemId && (
                                            <button
                                                type="button"
                                                aria-label={editingThisLine
                                                    ? "Szerkesztés bezárása" : `Tétel szerkesztése: ${item.name}`}
                                                title={editingThisLine
                                                    ? "Szerkesztés bezárása" : "Tétel szerkesztése"}
                                                aria-expanded={Boolean(editingThisLine)}
                                                disabled={busy}
                                                onClick={() => setEditingManual(editingThisLine
                                                    ? null
                                                    : {
                                                        id: item.lineItemId!,
                                                        name: item.name,
                                                        quantity: String(item.quantity ?? ""),
                                                        unit: item.unit,
                                                        price: String(item.unitPrice),
                                                        itemType: item.itemType ?? "OTHER",
                                                    })}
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
                                        {item.lineItemId && (
                                            <button
                                                type="button"
                                                aria-label={`Tétel eltávolítása: ${item.name}`}
                                                title="Tétel eltávolítása az ajánlatból"
                                                disabled={busy}
                                                onClick={() => onDeleteLine(item.lineItemId!)}
                                                className="shrink-0 rounded-lg p-2 text-slate-400 transition hover:bg-rose-50 hover:text-rose-700 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-rose-500 disabled:opacity-50"
                                            >
                                                <svg aria-hidden="true" viewBox="0 0 24 24" fill="none"
                                                     stroke="currentColor" strokeWidth="1.8" strokeLinecap="round"
                                                     strokeLinejoin="round" className="h-5 w-5">
                                                    <path d="M3 6h18"/>
                                                    <path d="M8 6V4h8v2"/>
                                                    <path d="m19 6-1 14H6L5 6"/>
                                                    <path d="M10 11v5M14 11v5"/>
                                                </svg>
                                            </button>
                                        )}
                                    </div>
                                </div>

                                <div className="mt-4 grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
                                    <label className="text-xs font-medium text-slate-600">
                                        Ajánlati mennyiség ({item.unit})
                                        <input
                                            aria-label={`Ajánlati mennyiség ${item.name} ${item.lineItemId}`}
                                            type="number" min="0.01" step="0.01"
                                            value={item.quantity ?? ""}
                                            disabled={busy}
                                            onChange={(event) => onUpdateQuantity(index, event.target.value)}
                                            className={`${inputClassName} mt-1`}
                                        />
                                        {item.quantity == null && (
                                            <span className="mt-1 block text-amber-800">
                                                A számított mennyiség nem érhető el. Itt kézzel is megadhatod.
                                            </span>
                                        )}
                                    </label>
                                    <label className="text-xs font-medium text-slate-600">
                                        Nettó egységár
                                        <input
                                            aria-label={`Nettó egységár ${item.name} ${item.lineItemId}`}
                                            type="number" min="0.01" step="1" value={item.unitPrice}
                                            disabled={busy}
                                            onChange={(event) => onUpdateUnitPrice(index, event.target.value)}
                                            className={`${inputClassName} mt-1`}
                                        />
                                        {item.priceOverridden && (
                                            <>
                                                <span className="mt-1 block text-amber-800">Egyedi ár alkalmazva</span>
                                                {item.userOverrideLine ? (
                                                    <span className="mt-1 block text-slate-500">
                                                        Kézzel megadott ajánlati ár
                                                    </span>
                                                ) : (
                                                    <input
                                                        aria-label={`Egyedi ár indoklása ${item.name}`}
                                                        value={item.priceOverrideReason ?? ""}
                                                        onChange={(event) => onUpdatePriceReason(index, event.target.value)}
                                                        placeholder="Az egyedi ár rövid indoka"
                                                        className={`${inputClassName} mt-1`}
                                                    />
                                                )}
                                            </>
                                        )}
                                        {!item.priceOverridden && item.catalogUnitPrice != null && (
                                            <span className="mt-1 block text-slate-500">
                                                Katalógus alapára: {formatCurrency(item.catalogUnitPrice)}
                                            </span>
                                        )}
                                    </label>
                                    <div className="text-xs font-medium text-slate-600">
                                        Nettó sorösszeg

                                        <p className="mt-2 text-base font-semibold text-slate-900">
                                            {formatCurrency(item.subtotal)}
                                        </p>
                                    </div>
                                    <div className="text-xs font-medium text-slate-600">
                                        Mértékegység
                                        <p className="mt-2 text-base text-slate-800">{item.unit}</p>
                                    </div>
                                </div>
                                {line && (
                                    <QuoteLineReview
                                        item={item}
                                        line={line}
                                        lineIndex={index}
                                        allLineItems={lineItems}
                                        quoteSnapshot={quoteSnapshot}
                                        coverageItem={coverageItems.find((candidate) => candidate.workId === line.workId)}
                                        warnings={coverageWarnings}
                                        settlementModeOverride={settlementModeOverrides[line.workId]}
                                        busy={busy}
                                        onAcknowledgeWarning={onAcknowledgeWarning}
                                        onUpdateParameter={onUpdateParameter}
                                        onUpdateSettlementMode={onUpdateSettlementMode}
                                        onResolveClarification={onResolveClarification}
                                    />
                                )}

                                {item.userOverrideLine && (
                                    <div className="mt-3 flex flex-wrap gap-2">
                                        {editingThisLine && (
                                            <div className="basis-full grid gap-2 sm:grid-cols-2">
                                                <input aria-label="Kézi tétel megnevezése" value={editingThisLine.name}
                                                       onChange={(event) => setEditingManual({
                                                           ...editingThisLine,
                                                           name: event.target.value
                                                       })}
                                                       className={inputClassName}/>
                                                <select aria-label="Kézi tétel típusa" value={editingThisLine.itemType}
                                                        onChange={(event) => setEditingManual({
                                                            ...editingThisLine,
                                                            itemType: event.target.value as CatalogItemType,
                                                        })} className={inputClassName}>
                                                    <option value="MATERIAL">Anyag</option>
                                                    <option value="LABOR">Munkadíj</option>
                                                    <option value="OTHER">Egyéb díj</option>
                                                    <option value="COMBINED">Anyag és munkadíj együtt</option>
                                                </select>
                                                <input aria-label="Kézi tétel mennyisége" type="number" min="0.01"
                                                       value={editingThisLine.quantity}
                                                       onChange={(event) => setEditingManual({
                                                           ...editingThisLine,
                                                           quantity: event.target.value
                                                       })}
                                                       className={inputClassName}/>
                                                <label className="text-xs font-medium text-slate-600">
                                                    Mértékegység
                                                    <UnitSelect value={editingThisLine.unit}
                                                                onChange={(unit) => setEditingManual({
                                                                    ...editingThisLine,
                                                                    unit,
                                                                })}
                                                                className={`${inputClassName} mt-1`}/>
                                                </label>
                                                <input aria-label="Kézi tétel nettó egységára" type="number" min="0.01"
                                                       value={editingThisLine.price}
                                                       onChange={(event) => setEditingManual({
                                                           ...editingThisLine,
                                                           price: event.target.value
                                                       })}
                                                       className={inputClassName}/>
                                                <button type="button" disabled={busy || !editingThisLine.name.trim()
                                                    || Number(editingThisLine.quantity) <= 0
                                                    || Number(editingThisLine.price) <= 0}
                                                        onClick={() => {
                                                            onUpdateManualLine(editingThisLine.id, {
                                                                name: editingThisLine.name,
                                                                quantity: Number(editingThisLine.quantity),
                                                                unit: editingThisLine.unit,
                                                                netUnitPrice: Number(editingThisLine.price),
                                                                itemType: editingThisLine.itemType,
                                                            });
                                                            setEditingManual(null);
                                                        }}
                                                        className="rounded-lg bg-brand-700 px-3 py-2 text-sm font-semibold text-white disabled:opacity-50">
                                                    Módosítások mentése
                                                </button>
                                            </div>
                                        )}
                                    </div>
                                )}

                            </article>
                        );
                    })}
                </div>
            )}

            {standaloneWarnings.length > 0 && (
                <div className="mt-5 space-y-2">
                    {standaloneWarnings.map((warning) => (
                        <div key={warning.warningId}
                             className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-amber-200 bg-amber-50 px-3 py-2">
                            <p className="text-sm text-amber-950">{warning.text}</p>
                            <Button type="button" variant={warning.acknowledged ? "ghost" : "secondary"}
                                    disabled={busy}
                                    onClick={() => onAcknowledgeWarning(warning.warningId, !warning.acknowledged)}>
                                {warning.acknowledged ? "Visszavonás" : "Ellenőriztem"}
                            </Button>
                        </div>
                    ))}
                </div>
            )}

            {workItemsNeedingManualLines.length > 0 && (
                <div className="mt-5 space-y-3">
                    <h3 className="text-sm font-semibold text-slate-900">A leírás alapján felismert munkák</h3>
                    {workItemsNeedingManualLines.map((work) => {
                        const snapshotWork = quoteSnapshot?.workItems.find((candidate) =>
                            candidate.workId === work.workId);
                        const originalRequest = snapshotWork?.originalRequest ?? work.explanation;
                        const showOriginalRequest = originalRequest.trim() !== work.name.trim();
                        const workLines = quoteSnapshot?.lineItems.filter((line) =>
                            line.workId === work.workId) ?? [];
                        const unmappedLines = snapshotWork?.unmappedLines ?? [];
                        const manualSuggestions = unmappedLines.length > 0
                            ? unmappedLines.map((unmapped, index) => ({
                                key: `work:${work.workId}:${unmapped.unmappedId ?? index}`,
                                unmappedId: unmapped.unmappedId ?? "",
                                name: work.name,
                            }))
                            : [{
                                key: `work:${work.workId}:new`,
                                unmappedId: null,
                                name: work.name,
                            }];
                        const canPrefillWorkQuantity = manualSuggestions.length === 1 && workLines.length === 0;
                        const settlementWarning = coverageWarnings.find((warning) =>
                            warning.text.startsWith("Az elszámolási mód AI-javaslatát")
                            && workLines.some((line) => line.calculationPlan?.reviewReasons.includes(warning.text)));
                        const settlementUnresolved = snapshotWork?.settlementMode === "UNSPECIFIED";
                        return (
                            <article key={work.workId}
                                     className="rounded-xl border border-amber-200 bg-amber-50/50 p-4">
                                <div className="flex flex-wrap items-start justify-between gap-2">
                                    <div>
                                        <p className="text-sm font-semibold text-slate-900">{work.name}</p>
                                        {showOriginalRequest && (
                                            <p className="mt-1 text-sm text-slate-600">{originalRequest}</p>
                                        )}
                                    </div>
                                    <span
                                        className="rounded-full bg-amber-100 px-2.5 py-1 text-xs font-semibold text-amber-900">
                                        {work.status === "EXCLUDED" ? "Kihagyva" : "Tétel szükséges"}
                                    </span>
                                </div>
                                {(settlementUnresolved || settlementWarning) && snapshotWork && (
                                    <div className="mt-3 rounded-lg border border-amber-200 bg-white px-3 py-3">
                                        <p className="text-sm text-amber-950">
                                            {settlementUnresolved
                                                ? "A forrás nem határozza meg az anyag elszámolását; válassz egy konkrét módot."
                                                : "Az AI elszámolási javaslatát ellenőrizd, majd válassz megfelelő módot."}
                                        </p>
                                        <label className="mt-2 block text-xs font-semibold text-amber-950">
                                            Elszámolási mód
                                            <select
                                                value={settlementModeOverrides[work.workId] ?? snapshotWork.settlementMode}
                                                disabled={busy}
                                                onChange={(event) => {
                                                    const mode = settlementModeFromValue(event.target.value);
                                                    if (mode) onUpdateSettlementMode(work.workId, mode);
                                                }}
                                                className="mt-1 w-full rounded-lg border border-amber-300 bg-white px-2.5 py-2 text-sm font-normal text-slate-800"
                                            >
                                                <option value="UNSPECIFIED" disabled>Választás szükséges</option>
                                                <option value="MATERIAL_AND_LABOR">Anyag és munkadíj</option>
                                                <option value="LABOR_ONLY">Csak munkadíj</option>
                                                <option value="CUSTOMER_SUPPLIED_MATERIAL">Az ügyfél biztosítja az
                                                    anyagot
                                                </option>
                                            </select>
                                        </label>
                                        {settlementWarning && !settlementWarning.acknowledged && (
                                            <Button type="button" variant="secondary" disabled={busy} className="mt-2"
                                                    onClick={() => onAcknowledgeWarning(settlementWarning.warningId, true)}>
                                                A javaslatot ellenőriztem
                                            </Button>
                                        )}
                                    </div>
                                )}
                                {work.status !== "EXCLUDED" && (
                                    <div className="mt-3 space-y-3">
                                        {manualSuggestions.map((suggestion) => {
                                            const draft = manualLineDraft(
                                                suggestion.key,
                                                suggestion.name,
                                                canPrefillWorkQuantity ? work.quantity : null,
                                                canPrefillWorkQuantity ? work.unit : null,
                                            );
                                            const quantity = Number(draft.quantity);
                                            const price = Number(draft.price);
                                            const canAdd = Boolean(draft.name.trim() && draft.unit.trim())
                                                && Number.isFinite(quantity) && quantity > 0
                                                && Number.isFinite(price) && price > 0;

                                            return (
                                                <div key={suggestion.key}
                                                     className="rounded-lg border border-amber-200 bg-white p-3">
                                                    <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
                                                        <label className="text-xs font-medium text-slate-600">
                                                            Megnevezés
                                                            <input value={draft.name} disabled={busy}
                                                                   onChange={(event) => updateManualLineDraft(
                                                                       suggestion.key, {
                                                                           ...draft, name: event.target.value,
                                                                       })}
                                                                   className={`${inputClassName} mt-1`}/>
                                                        </label>
                                                        <label className="text-xs font-medium text-slate-600">
                                                            Tétel típusa
                                                            <select value={draft.itemType} disabled={busy}
                                                                    onChange={(event) => updateManualLineDraft(
                                                                        suggestion.key, {
                                                                            ...draft,
                                                                            itemType: event.target.value as CatalogItemType,
                                                                        })}
                                                                    className={`${inputClassName} mt-1`}>
                                                                <option value="MATERIAL">Anyag</option>
                                                                <option value="LABOR">Munkadíj</option>
                                                                <option value="OTHER">Egyéb díj</option>
                                                                <option value="COMBINED">Anyag és munkadíj együtt
                                                                </option>
                                                            </select>
                                                        </label>
                                                        <label className="text-xs font-medium text-slate-600">
                                                            Mennyiség
                                                            <input type="number" min="0.01" step="any"
                                                                   value={draft.quantity} disabled={busy}
                                                                   onChange={(event) => updateManualLineDraft(
                                                                       suggestion.key, {
                                                                           ...draft, quantity: event.target.value,
                                                                       })}
                                                                   className={`${inputClassName} mt-1`}/>
                                                        </label>
                                                        <label className="text-xs font-medium text-slate-600">
                                                            Mértékegység
                                                            <UnitSelect value={draft.unit} disabled={busy} allowEmpty
                                                                        onChange={(unit) => updateManualLineDraft(
                                                                            suggestion.key, {...draft, unit})}
                                                                        className={`${inputClassName} mt-1`}/>
                                                        </label>
                                                        <label className="text-xs font-medium text-slate-600">
                                                            Nettó egységár (Ft)
                                                            <input type="number" min="0.01" step="any"
                                                                   value={draft.price} disabled={busy}
                                                                   onChange={(event) => updateManualLineDraft(
                                                                       suggestion.key, {
                                                                           ...draft, price: event.target.value,
                                                                       })}
                                                                   className={`${inputClassName} mt-1`}/>
                                                        </label>
                                                    </div>
                                                    <Button type="button" disabled={busy || !canAdd} className="mt-3"
                                                            onClick={() => onAddManualLine({
                                                                name: draft.name,
                                                                quantity,
                                                                unit: draft.unit,
                                                                netUnitPrice: price,
                                                                itemType: draft.itemType,
                                                                workId: work.workId,
                                                                unmappedId: suggestion.unmappedId ?? undefined,
                                                            })}>
                                                        Tétel hozzáadása
                                                    </Button>
                                                </div>
                                            );
                                        })}
                                    </div>
                                )}
                                {work.status === "EXCLUDED" ? (
                                    <Button type="button" variant="ghost" disabled={busy} className="mt-2"
                                            onClick={() => onSetWorkDecision(work.workId, "NEEDS_REVIEW")}>
                                        Döntés visszavonása
                                    </Button>
                                ) : (
                                    <Button type="button" variant="secondary" disabled={busy}
                                            className="mt-2 border-rose-300 bg-rose-50 text-rose-900 hover:border-rose-400 hover:bg-rose-100"
                                            onClick={() => onSetWorkDecision(work.workId, "EXCLUDED")}>
                                        Kihagyom ezt a munkát az ajánlatból
                                    </Button>
                                )}
                            </article>
                        );
                    })}
                </div>
            )}

            {aiRecommendations.length > 0 && (
                <div className="mt-5 space-y-3">
                    <div>
                        <h3 className="text-sm font-semibold text-slate-900">AI-ajánlások</h3>
                        <p className="mt-1 text-sm text-slate-600">
                            Az AI ezeket kiegészítő munkaként javasolta. Ha szeretnéd szerepeltetni őket az
                            ajánlatban, add meg az ajánlati adatokat; különben töröld a javaslatot.
                        </p>
                    </div>
                    {aiRecommendations.map((work) => {
                        const draftKey = `recommendation:${work.workId}`;
                        const draft = manualLineDraft(draftKey, work.originalRequest);
                        const quantity = Number(draft.quantity);
                        const price = Number(draft.price);
                        const canAdd = Boolean(draft.name.trim() && draft.unit)
                            && Number.isFinite(quantity) && quantity > 0
                            && Number.isFinite(price) && price > 0;
                        return (
                            <article key={work.workId}
                                     className="rounded-xl border border-blue-200 bg-blue-50/50 p-4">
                                <div className="flex flex-wrap items-center justify-between gap-2">
                                    <span
                                        className="rounded-full bg-blue-100 px-2.5 py-1 text-xs font-semibold text-blue-900">
                                        AI-ajánlás
                                    </span>
                                    {work.explanation && (
                                        <p className="basis-full text-sm text-slate-600">{work.explanation}</p>
                                    )}
                                </div>
                                <div className="mt-3 grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
                                    <label className="text-xs font-medium text-slate-600">
                                        Tétel megnevezése
                                        <input
                                            value={draft.name}
                                            disabled={busy}
                                            onChange={(event) => updateManualLineDraft(draftKey, {
                                                ...draft, name: event.target.value,
                                            })}
                                            className={`${inputClassName} mt-1`}
                                        />
                                    </label>
                                    <label className="text-xs font-medium text-slate-600">
                                        Mennyiség
                                        <input
                                            type="number" min="0.01" step="any"
                                            value={draft.quantity}
                                            disabled={busy}
                                            onChange={(event) => updateManualLineDraft(draftKey, {
                                                ...draft, quantity: event.target.value,
                                            })}
                                            className={`${inputClassName} mt-1`}
                                        />
                                    </label>
                                    <label className="text-xs font-medium text-slate-600">
                                        Mértékegység
                                        <UnitSelect
                                            value={draft.unit}
                                            disabled={busy}
                                            allowEmpty
                                            onChange={(unit) => updateManualLineDraft(draftKey, {
                                                ...draft, unit,
                                            })}
                                            className={`${inputClassName} mt-1`}
                                        />
                                    </label>
                                    <label className="text-xs font-medium text-slate-600">
                                        Nettó egységár (Ft)
                                        <input
                                            type="number" min="0.01" step="any"
                                            value={draft.price}
                                            disabled={busy}
                                            onChange={(event) => updateManualLineDraft(draftKey, {
                                                ...draft, price: event.target.value,
                                            })}
                                            className={`${inputClassName} mt-1`}
                                        />
                                    </label>
                                    <label className="text-xs font-medium text-slate-600">
                                        Tétel típusa
                                        <select
                                            value={draft.itemType}
                                            disabled={busy}
                                            onChange={(event) => updateManualLineDraft(draftKey, {
                                                ...draft, itemType: event.target.value as CatalogItemType,
                                            })}
                                            className={`${inputClassName} mt-1`}
                                        >
                                            <option value="MATERIAL">Anyag</option>
                                            <option value="LABOR">Munkadíj</option>
                                            <option value="OTHER">Egyéb díj</option>
                                            <option value="COMBINED">Anyag és munkadíj együtt</option>
                                        </select>
                                    </label>
                                </div>
                                <div className="mt-3 flex flex-wrap gap-2">
                                    <Button
                                        type="button"
                                        disabled={busy || !canAdd}
                                        onClick={() => onAddManualLine({
                                            name: draft.name,
                                            quantity,
                                            unit: draft.unit,
                                            netUnitPrice: price,
                                            itemType: draft.itemType,
                                            workId: work.workId,
                                        })}
                                    >
                                        Felveszem az ajánlatba
                                    </Button>
                                    <button
                                        type="button"
                                        disabled={busy}
                                        onClick={() => onDeleteAiRecommendation(work.workId)}
                                        className="rounded-lg border border-rose-200 px-3 py-1.5 text-sm font-semibold text-rose-800 disabled:opacity-50"
                                    >
                                        Javaslat törlése
                                    </button>
                                </div>
                            </article>
                        );
                    })}
                </div>
            )}

            <details className="mt-5 rounded-xl border border-slate-200 bg-slate-50 p-4">
                <summary className="cursor-pointer text-sm font-semibold text-slate-800">Új egyszeri tétel hozzáadása
                </summary>
                <div
                    className="mt-3 flex items-start gap-3 rounded-xl border border-blue-200 bg-blue-50 px-3 py-3 text-sm text-slate-700 sm:px-4">
                    <span className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-white shadow-sm">
                        <InfoIcon className="h-4 w-4 text-[10px] text-blue-600"/>
                    </span>
                    <p className="pt-0.5">
                        Itt olyan munkát, anyagot vagy egyéb díjat adhatsz az ajánlathoz, amely még nem szerepel a
                        tételek között. A felvett tétel csak ehhez az ajánlathoz kerül hozzá, az árjegyzéked nem
                        változik.
                    </p>
                </div>
                <div className="mt-3 grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
                    <label className="text-xs font-medium text-slate-600">Megnevezés
                        <input value={manualName} onChange={(event) => setManualName(event.target.value)}
                               disabled={busy} className={`${inputClassName} mt-1`}/>
                    </label>
                    <label className="text-xs font-medium text-slate-600">Kapcsolódó munkafázis
                        <select value={manualWorkId} onChange={(event) => setManualWorkId(event.target.value)}
                                disabled={busy} className={`${inputClassName} mt-1`}>
                            <option value="">Önálló tétel</option>
                            {quoteSnapshot?.workItems.map((work) => (
                                <option key={work.workId} value={work.workId}>{work.originalRequest}</option>
                            ))}
                        </select>
                    </label>
                    <label className="text-xs font-medium text-slate-600">Tétel típusa
                        <select value={manualType}
                                onChange={(event) => setManualType(event.target.value as CatalogItemType)}
                                disabled={busy} className={`${inputClassName} mt-1`}>
                            <option value="MATERIAL">Anyag</option>
                            <option value="LABOR">Munkadíj</option>
                            <option value="OTHER">Egyéb díj</option>
                            <option value="COMBINED">Anyag és munkadíj együtt</option>
                        </select>
                    </label>
                    <label className="text-xs font-medium text-slate-600">Mennyiség
                        <input type="number" min="0.01" step="any" value={manualQuantity}
                               onChange={(event) => setManualQuantity(event.target.value)}
                               disabled={busy} className={`${inputClassName} mt-1`}/>
                    </label>
                    <label className="text-xs font-medium text-slate-600">Mértékegység
                        <UnitSelect value={manualUnit} onChange={setManualUnit}
                                    disabled={busy} className={`${inputClassName} mt-1`}/>
                    </label>
                    <label className="text-xs font-medium text-slate-600">Nettó egységár (Ft)
                        <input type="number" min="0.01" step="any" value={manualPrice}
                               onChange={(event) => setManualPrice(event.target.value)}
                               disabled={busy} className={`${inputClassName} mt-1`}/>
                    </label>
                </div>
                <button type="button" disabled={busy || !manualName.trim()
                    || Number(manualQuantity) <= 0 || Number(manualPrice) <= 0 || !manualUnit.trim()}
                        onClick={() => {
                            onAddManualLine({
                                name: manualName, quantity: Number(manualQuantity), unit: manualUnit,
                                netUnitPrice: Number(manualPrice), itemType: manualType,
                                workId: manualWorkId || undefined,
                            });
                            setManualName("");
                            setManualQuantity("1");
                            setManualPrice("");
                        }}
                        className="mt-3 rounded-lg bg-brand-700 px-3 py-2 text-sm font-semibold text-white disabled:opacity-50">
                    Tétel hozzáadása
                </button>
            </details>
        </section>
    );
}
