import {useState} from "react";
import type {CatalogItemType, DraftLineItem, DraftQuoteSnapshot} from "@/lib/types";
import {parameterLabel} from "@/lib/quoteParameters";
import {Button} from "@/components/ui/Button";
import {InfoIcon} from "@/components/ui/InfoIcon";

type Props = {
    lineItems: DraftLineItem[];
    quoteSnapshot: DraftQuoteSnapshot | null;
    busy: boolean;
    onUpdateQuantity: (index: number, value: string) => void;
    onUpdateUnitPrice: (index: number, value: string) => void;
    onUpdatePriceReason: (index: number, value: string) => void;
    onUpdateParameter: (lineIndex: number, parameterIndex: number, value: string) => void;
    onApproveAssumptions: (lineIndex: number, approved: boolean) => void;
    onApproveAllAssumptions: () => void;
    onRejectAssumption: (lineIndex: number, parameterIndex: number) => void;
    onAddManualLine: (input: {
        name: string; quantity: number; unit: string; netUnitPrice: number;
        itemType: CatalogItemType; workId?: string;
    }) => void;
    onDeleteAiRecommendation: (workId: string) => void;
    onUpdateManualLine: (lineItemId: string, input: {
        name: string; quantity: number; unit: string; netUnitPrice: number;
        itemType: CatalogItemType;
    }) => void;
    onDeleteLine: (lineItemId: string) => void;
};

const inputClassName = "w-full rounded-lg border border-slate-200 bg-white px-2.5 py-2 text-sm text-slate-800 outline-none transition focus:border-brand-300 focus:ring-4 focus:ring-brand-500/10 disabled:bg-slate-50";

function formatCurrency(value: number | null): string {
    return value == null
        ? "Nincs még kiszámítva"
        : `${new Intl.NumberFormat("hu-HU", {maximumFractionDigits: 0}).format(value)} Ft`;
}

function formatQuantityUnit(unit: string): string {
    const labels: Record<string, string> = {
        MILLIMETER: "mm",
        CENTIMETER: "cm",
        METER: "m",
        SQUARE_METER: "m²",
        CUBIC_METER: "m³",
        LITER: "l",
        SQUARE_METER_PER_LITER: "m²/l",
        EACH: "db",
        PERCENT: "%",
        SCALAR: "",
        KILOGRAM: "kg",
        HOUR: "óra",
    };
    return labels[unit] ?? unit;
}

function formatQuantity(value: number, unit: string): string {
    const formattedUnit = formatQuantityUnit(unit);
    return `${value}${formattedUnit ? ` ${formattedUnit}` : ""}`;
}

export function QuoteLineItemsEditor({
                                         lineItems,
                                         quoteSnapshot,
                                         busy,
                                         onUpdateQuantity,
                                         onUpdateUnitPrice,
                                         onUpdatePriceReason,
                                         onUpdateParameter,
                                         onApproveAssumptions,
                                         onApproveAllAssumptions,
                                         onRejectAssumption,
                                         onAddManualLine,
                                         onDeleteAiRecommendation,
                                         onUpdateManualLine,
                                         onDeleteLine,
                                     }: Props) {
    const [expanded, setExpanded] = useState<Record<string, boolean>>({});
    const [manualName, setManualName] = useState("");
    const [manualQuantity, setManualQuantity] = useState("1");
    const [manualUnit, setManualUnit] = useState("db");
    const [manualPrice, setManualPrice] = useState("");
    const [manualType, setManualType] = useState<CatalogItemType>("OTHER");
    const [manualWorkId, setManualWorkId] = useState("");
    const [editingManual, setEditingManual] = useState<{
        id: string; name: string; quantity: string; unit: string; price: string; itemType: CatalogItemType;
    } | null>(null);
    const [aiRecommendationDrafts, setAiRecommendationDrafts] = useState<Record<string, {
        name: string; quantity: string; unit: string; price: string; itemType: CatalogItemType;
    }>>({});
    const aiRecommendations = quoteSnapshot?.workItems.filter((work) =>
        !work.explicitlyRequested && work.recognitionStatus === "NEEDS_REVIEW") ?? [];

    function aiRecommendationDraft(workId: string, name: string) {
        return aiRecommendationDrafts[workId] ?? {
            name, quantity: "", unit: "", price: "", itemType: "OTHER" as CatalogItemType,
        };
    }

    function updateAiRecommendationDraft(
        workId: string,
        draft: { name: string; quantity: string; unit: string; price: string; itemType: CatalogItemType },
    ) {
        setAiRecommendationDrafts((current) => ({...current, [workId]: draft}));
    }

    return (
        <section
            id="quote-lines"
            className="scroll-mt-24 min-w-0 rounded-2xl border border-slate-200 bg-white p-5 shadow-sm shadow-slate-900/[0.02] sm:p-6">
            <div>
                <p className="text-xs font-semibold uppercase tracking-wide text-slate-500">Ajánlat részletei</p>
                <h2 className="mt-1 text-lg font-semibold text-slate-900">Munkák és ajánlati sorok</h2>
                {lineItems.some((item) => item.calculationParameters?.some((parameter) =>
                    parameter.source === "AI_ASSUMPTION" && parameter.value !== null
                    && !parameter.approved && !parameter.rejected)) && (
                    <Button
                        type="button"
                        variant="secondary"
                        disabled={busy}
                        onClick={onApproveAllAssumptions}
                        className="mt-3"
                    >
                        Becslések elfogadása
                    </Button>
                )}
                <div
                    className="mt-3 flex items-start gap-3 rounded-xl border border-blue-200 bg-blue-50 px-3 py-3 text-sm text-slate-700 sm:px-4">
                    <span className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-white shadow-sm">
                        <InfoIcon className="h-4 w-4 text-[10px] text-blue-600"/>
                    </span>
                    <p className="pt-0.5">
                        Az ajánlatban módosított ár csak erre az ajánlatra érvényes. A katalógusban szereplő ár
                        változatlan marad.
                    </p>
                </div>
            </div>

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
                        const work = quoteSnapshot?.workItems.find((candidate) =>
                            candidate.workId === line?.workId);
                        const lineExplanation = work?.source === "USER_OVERRIDE"
                        && work.explanation === "AI-javaslatként felvetted az ajánlatba."
                            ? "Az AI javasolta; te vetted fel az ajánlatba."
                            : line?.explanation;
                        const status = line?.calculationResult.status;
                        const hasInferredParameters = item.calculationParameters?.some((parameter) =>
                            parameter.source === "AI_INFERENCE") ?? false;
                        const needsApproval = item.calculationParameters?.some((parameter) =>
                                parameter.source === "AI_ASSUMPTION" && !parameter.rejected)
                            || Boolean(line?.assumptions.length);
                        const inferenceOnly = hasInferredParameters && !needsApproval;
                        const expandedLine = expanded[item.lineItemId ?? String(index)] ?? false;
                        const editingThisLine = editingManual?.id === item.lineItemId ? editingManual : null;
                        const originalQuantity = line?.requiredQuantity;
                        const calculatedQuantity = line?.userOverrideQuantity ?? line?.customerChargeQuantity;

                        return (
                            <article
                                id={item.lineItemId ? `quote-line-${item.lineItemId}` : undefined}
                                key={item.lineItemId ?? index}
                                className="rounded-xl border border-slate-200 bg-white p-4">
                                <div className="flex flex-wrap items-start justify-between gap-3">
                                    <div className="min-w-0">
                                        <p className="break-words text-base font-semibold text-slate-900">{item.name}</p>
                                        {work && <p className="mt-1 text-sm text-slate-600">{work.originalRequest}</p>}
                                        <p className="mt-1 text-xs text-slate-500">
                                            {originalQuantity
                                                ? `Kiinduló számított mennyiség: ${formatQuantity(originalQuantity.value, originalQuantity.unit)}`
                                                : "A mennyiség a hiányzó adatok megadása után számítható ki"}
                                            {calculatedQuantity && line?.userOverrideQuantity
                                                ? ` · Ajánlati mennyiség: ${formatQuantity(calculatedQuantity.value, calculatedQuantity.unit)}`
                                                : ""}
                                        </p>
                                    </div>
                                    <span className={`rounded-full px-2.5 py-1 text-xs font-semibold ${
                                        status === "VALID" ? "bg-emerald-50 text-emerald-800"
                                            : status === "ESTIMATE" ? "bg-amber-50 text-amber-900"
                                                : status === "INVALID" ? "bg-rose-50 text-rose-800"
                                                    : "bg-amber-50 text-amber-900"
                                    }`}>
                                        {status === "VALID" ? "Számítás rendben"
                                            : status === "ESTIMATE" ? "Becslés – átnézendő"
                                                : status === "INVALID" ? "Érvénytelen számítás"
                                                    : status === "NEEDS_INPUT" ? "Adat szükséges"
                                                        : status === "NEEDS_REVIEW" ? "Ellenőrzés szükséges"
                                                            : "Ellenőrizendő"}
                                    </span>
                                </div>

                                {lineExplanation && item.userOverrideLine ? (
                                    <div role="note"
                                         className="mt-3 flex items-start gap-3 rounded-xl border border-blue-200 bg-blue-50 px-3 py-3 text-sm text-slate-700">
                                        <span
                                            className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-white shadow-sm">
                                            <InfoIcon className="h-4 w-4 text-[10px] text-blue-600"/>
                                        </span>
                                        <p className="pt-0.5">{lineExplanation}</p>
                                    </div>
                                ) : lineExplanation ? (
                                    <p className="mt-3 rounded-lg bg-slate-50 px-3 py-2 text-sm text-slate-700">
                                        {lineExplanation}
                                    </p>
                                ) : null}
                                {line?.calculationResult.issues.slice(0, 1).map((issue, issueIndex) => (
                                    <p key={`${issue.code}-${issueIndex}`}
                                       className="mt-2 text-sm font-medium text-amber-800">{issue.message}</p>
                                ))}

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

                                {item.lineItemId && (
                                    <button type="button" disabled={busy}
                                            onClick={() => onDeleteLine(item.lineItemId!)}
                                            className="mt-3 rounded-lg border border-rose-200 px-3 py-1.5 text-xs font-semibold text-rose-800">
                                        Tétel eltávolítása az ajánlatból
                                    </button>
                                )}
                                {item.userOverrideLine && (
                                    <div className="mt-3 flex flex-wrap gap-2">
                                        <button type="button" disabled={busy}
                                                onClick={() => setEditingManual(editingManual?.id === item.lineItemId
                                                    ? null
                                                    : {
                                                        id: item.lineItemId ?? "",
                                                        name: item.name,
                                                        quantity: String(item.quantity ?? ""),
                                                        unit: item.unit,
                                                        price: String(item.unitPrice),
                                                        itemType: item.itemType ?? "OTHER",
                                                    })}
                                                className="rounded-lg border border-slate-300 px-3 py-1.5 text-xs font-semibold text-slate-700">
                                            {editingThisLine ? "Szerkesztés bezárása" : "Kézi tétel szerkesztése"}
                                        </button>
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
                                                <input aria-label="Kézi tétel mértékegysége"
                                                       value={editingThisLine.unit}
                                                       onChange={(event) => setEditingManual({
                                                           ...editingThisLine,
                                                           unit: event.target.value
                                                       })}
                                                       className={inputClassName}/>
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

                                {(item.calculationParameters?.some((parameter) =>
                                        parameter.source === "AI_ASSUMPTION"
                                        || parameter.source === "AI_INFERENCE"
                                        || parameter.value == null)
                                    || Boolean(line?.assumptions.length)) && (
                                    <div className={`mt-4 rounded-lg border p-3 ${
                                        inferenceOnly
                                            ? "border-blue-200 bg-blue-50/70"
                                            : "border-amber-200 bg-amber-50/70"
                                    }`}>
                                        <p className={`text-sm font-semibold ${
                                            inferenceOnly ? "text-blue-950" : "text-amber-950"
                                        }`}>
                                            {inferenceOnly
                                                ? "AI-következtetés – szerkeszthető kiinduló adat"
                                                : "Kalkulációs adatok ellenőrzése"}
                                        </p>
                                        {line?.assumptions.length ? (
                                            <ul className="mt-2 list-inside list-disc space-y-1 text-sm text-amber-950">
                                                {line.assumptions.map((assumption, assumptionIndex) => (
                                                    <li key={`${item.lineItemId}-assumption-${assumptionIndex}`}>
                                                        {assumption}
                                                    </li>
                                                ))}
                                            </ul>
                                        ) : null}
                                        <div className="mt-2 grid gap-3 sm:grid-cols-2">
                                            {item.calculationParameters?.map((parameter, parameterIndex) => (
                                                <label key={parameter.id}
                                                       className={`text-xs font-medium ${
                                                           inferenceOnly ? "text-blue-950" : "text-amber-950"
                                                       }`}>
                                                    {parameterLabel(parameter.id)} ({parameter.unit})
                                                    <input
                                                        aria-label={`${parameterLabel(parameter.id)} ${item.name}`}
                                                        type="number" min="0" step="any"
                                                        value={parameter.value ?? ""}
                                                        disabled={busy}
                                                        onChange={(event) => onUpdateParameter(
                                                            index, parameterIndex, event.target.value)}
                                                        className={`${inputClassName} mt-1`}
                                                    />
                                                    <span className="mt-1 block font-normal">
                                                        {parameter.source === "AI_ASSUMPTION"
                                                            ? "AI által feltételezett érték"
                                                            : parameter.source === "AI_INFERENCE"
                                                                ? "A megadott szobaterületből következtetve; külön jóváhagyás nem szükséges"
                                                                : parameter.source === "CATALOG_DEFAULT"
                                                                    ? "Katalógus alapbeállítás"
                                                                    : "Ügyféltől vagy kézi módosításból"}
                                                    </span>
                                                </label>
                                            ))}
                                        </div>
                                        {needsApproval && (
                                            <label className="mt-3 flex items-start gap-2 text-sm text-amber-950">
                                                <input
                                                    type="checkbox"
                                                    checked={item.assumptionsApproved ?? false}
                                                    disabled={busy}
                                                    onChange={(event) => onApproveAssumptions(index, event.target.checked)}
                                                    className="mt-0.5 h-4 w-4 rounded border-amber-400"
                                                />
                                                <span>Jóváhagyom a fenti adatokat és feltételezéseket</span>
                                            </label>
                                        )}
                                        {item.calculationParameters?.map((parameter, parameterIndex) =>
                                            parameter.source === "AI_ASSUMPTION" && !parameter.rejected ? (
                                                <button key={`reject-${parameter.id}`} type="button"
                                                        disabled={busy}
                                                        onClick={() => onRejectAssumption(index, parameterIndex)}
                                                        className="mt-2 text-xs font-semibold text-rose-800 underline">
                                                    Feltételezés elutasítása: {parameterLabel(parameter.id)}
                                                </button>
                                            ) : parameter.rejected ? (
                                                <p key={`rejected-${parameter.id}`}
                                                   className="mt-2 text-xs text-rose-800">
                                                    Elutasított feltételezés; adj meg tényleges értéket.
                                                </p>
                                            ) : null)}
                                    </div>
                                )}

                                {line?.calculationPlan && line.calculationResult.trace.length > 0 && (
                                    <details className="mt-3 text-xs text-slate-600">
                                        <summary className="cursor-pointer font-medium text-slate-700">
                                            Számítás részletei
                                        </summary>
                                        <ol className="mt-2 list-inside list-decimal space-y-1">
                                            {line.calculationResult.trace.map((step) => (
                                                <li key={step.stepId}>
                                                    {step.operation === "AREA" ? "Terület" : step.operation === "VOLUME"
                                                        ? "Térfogat" : step.operation === "PERIMETER"
                                                            ? "Kerület" : "Mennyiség"}
                                                    {step.result ? `: ${formatQuantity(step.result.value, step.result.unit)}` : ""}
                                                </li>
                                            ))}
                                        </ol>
                                    </details>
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
                        const draft = aiRecommendationDraft(work.workId, work.originalRequest);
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
                                            onChange={(event) => updateAiRecommendationDraft(work.workId, {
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
                                            onChange={(event) => updateAiRecommendationDraft(work.workId, {
                                                ...draft, quantity: event.target.value,
                                            })}
                                            className={`${inputClassName} mt-1`}
                                        />
                                    </label>
                                    <label className="text-xs font-medium text-slate-600">
                                        Mértékegység
                                        <select
                                            value={draft.unit}
                                            disabled={busy}
                                            onChange={(event) => updateAiRecommendationDraft(work.workId, {
                                                ...draft, unit: event.target.value,
                                            })}
                                            className={`${inputClassName} mt-1`}
                                        >
                                            <option value="">Válassz mértékegységet</option>
                                            <option value="db">db</option>
                                            <option value="m">m</option>
                                            <option value="m2">m²</option>
                                            <option value="m3">m³</option>
                                            <option value="cm">cm</option>
                                            <option value="mm">mm</option>
                                            <option value="kg">kg</option>
                                            <option value="l">l</option>
                                            <option value="ora">óra</option>
                                            <option value="m2/l">m²/l</option>
                                            <option value="%">%</option>
                                        </select>
                                    </label>
                                    <label className="text-xs font-medium text-slate-600">
                                        Nettó egységár (Ft)
                                        <input
                                            type="number" min="0.01" step="any"
                                            value={draft.price}
                                            disabled={busy}
                                            onChange={(event) => updateAiRecommendationDraft(work.workId, {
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
                                            onChange={(event) => updateAiRecommendationDraft(work.workId, {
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
                        <input value={manualUnit} onChange={(event) => setManualUnit(event.target.value)}
                               disabled={busy} placeholder="db, m, m2, m3..."
                               className={`${inputClassName} mt-1`}/>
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
