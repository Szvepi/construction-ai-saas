import {useEffect, useState} from "react";
import Link from "next/link";
import {apiFetch} from "@/lib/api";
import type {
    CatalogItem,
    ClarificationAction,
    CoverageStatus,
    CoverageWarning,
    CoverageWorkItem,
    DraftLineItem,
    DraftQuoteSnapshot,
    QuoteSetupStatus,
    WorkMappingPreviewResponse,
} from "@/lib/types";
import {parameterLabel} from "@/lib/quoteParameters";
import {Button} from "@/components/ui/Button";

type Props = {
    emailId: number;
    draftId: number | null;
    clientName: string;
    additionalNotes: string;
    includeAdditionalNotes: boolean;
    coverageItems: CoverageWorkItem[];
    coverageWarnings: CoverageWarning[];
    savedCoverageDecisionId: string | null;
    lineItems: DraftLineItem[];
    quoteSnapshot: DraftQuoteSnapshot | null;
    catalogItems: CatalogItem[];
    busy: boolean;
    notesDirty: boolean;
    notesSaving: boolean;
    saveSuccess: string | null;
    analysisFresh: boolean;
    quoteSetupStatus: QuoteSetupStatus | null;
    quoteSetupError: string | null;
    onAnalyze: () => void;
    onCreateManualDraft: () => void;
    onSaveAdditionalNotes: () => void;
    onClientNameChange: (value: string) => void;
    onAdditionalNotesChange: (value: string) => void;
    onIncludeAdditionalNotesChange: (value: boolean) => void;
    onSetWorkDecision: (workId: string, status: CoverageStatus, lineItemId?: string) => void;
    onApproveEstimate: (workId: string) => void;
    onAcknowledgeWarning: (warningId: string, acknowledged: boolean) => void;
    onAddCatalogLine: (
        workId: string, catalogItemId: number, unmappedId: string | null,
        parameters: { id: string; value: number; unit: string }[]
    ) => void;
    onResolveClarification: (
        clarificationId: string, action: ClarificationAction, value?: number
    ) => void;
};

type ClarificationQuestion = DraftQuoteSnapshot["workItems"][number]["clarificationQuestions"][number];
type ClarificationInputState = { value: string; touched: boolean };

function capitalizeFirstLetter(value: string): string {
    return value.charAt(0).toLocaleUpperCase("hu-HU") + value.slice(1);
}

function hasDistinctExplanation(name: string, explanation: string): boolean {
    const normalize = (value: string) => value.trim().replace(/\s+/g, " ").toLocaleLowerCase("hu-HU");
    return normalize(name) !== normalize(explanation);
}

function CatalogLineMapper({
                               work,
                               unmappedId,
                               draftId,
                               catalogItems,
                               busy,
                               onAdd,
                           }: {
    work: CoverageWorkItem;
    unmappedId?: string | null;
    draftId: number | null;
    catalogItems: CatalogItem[];
    busy: boolean;
    onAdd: (
        workId: string, catalogItemId: number, unmappedId: string | null,
        parameters: { id: string; value: number; unit: string }[]
    ) => void;
}) {
    const [catalogItemId, setCatalogItemId] = useState<number | "">("");
    const [query, setQuery] = useState("");
    const [preview, setPreview] = useState<WorkMappingPreviewResponse | null>(null);
    const [parameterValues, setParameterValues] = useState<Record<string, string>>({});
    const [previewError, setPreviewError] = useState<string | null>(null);
    const [loadingPreview, setLoadingPreview] = useState(false);
    const filteredCatalog = catalogItems.filter((item) =>
        `${item.name} ${item.unit}`.toLocaleLowerCase("hu-HU")
            .includes(query.trim().toLocaleLowerCase("hu-HU")));
    const selected = catalogItems.find((item) => item.id === catalogItemId);

    useEffect(() => {
        let active = true;
        if (!draftId || catalogItemId === "") {
            setPreview(null);
            setParameterValues({});
            setPreviewError(null);
            return () => {
                active = false;
            };
        }
        setLoadingPreview(true);
        setPreviewError(null);
        const params = new URLSearchParams({
            workId: work.workId,
            catalogItemId: String(catalogItemId),
        });
        if (unmappedId) params.set("unmappedId", unmappedId);
        apiFetch<WorkMappingPreviewResponse>(
            `/api/drafts/${draftId}/work-mappings/preview?${params.toString()}`
        ).then((data) => {
            if (!active) return;
            setPreview(data);
            setParameterValues(Object.fromEntries(data.parameters.map((parameter) => [
                parameter.id, parameter.displayValue == null ? "" : String(parameter.displayValue),
            ])));
        }).catch((error: unknown) => {
            if (active) setPreviewError(error instanceof Error ? error.message : "A számítási adatok nem tölthetők be.");
        }).finally(() => {
            if (active) setLoadingPreview(false);
        });
        return () => {
            active = false;
        };
    }, [draftId, catalogItemId, work.workId, unmappedId]);

    return (
        <div className="mt-3 grid gap-2">
            <label className="text-xs font-medium text-slate-600">
                Keresés a saját katalógusban
                <input
                    value={query}
                    onChange={(event) => setQuery(event.target.value)}
                    disabled={busy}
                    placeholder="Például: térkő lerakás"
                    className="mt-1 w-full rounded-lg border border-slate-200 px-2.5 py-2 text-sm"
                />
                <select
                    value={catalogItemId}
                    onChange={(event) => setCatalogItemId(event.target.value ? Number(event.target.value) : "")}
                    disabled={busy}
                    className="mt-1 w-full rounded-lg border border-slate-200 bg-white px-2.5 py-2 text-sm"
                >
                    <option value="">Válassz a saját katalógusból</option>
                    {filteredCatalog.map((item) => (
                        <option key={item.id} value={item.id}>{item.name} ({item.unit})</option>
                    ))}
                </select>
            </label>
            {loadingPreview && <p className="text-xs text-slate-500">Számítási bemenetek betöltése…</p>}
            {previewError && <p role="alert" className="text-xs text-rose-700">{previewError}</p>}
            {preview && (
                <>
                    <p className="text-xs text-slate-600">
                        {preview.calculationStatus === "NEEDS_INPUT"
                            ? "Add meg a hiányzó adatokat; ezek nélkül nem készül végleges mennyiség."
                            : preview.calculationStatus === "INVALID"
                                ? "Ehhez a tételhez nem használható érvényes számítás. Válassz másik katalógustételt."
                                : `A számítás ${preview.outputUnit} egységben készül.`}
                    </p>
                    <div className="grid gap-2 sm:grid-cols-2">
                        {preview.parameters.filter((parameter) => parameter.editable).map((parameter) => (
                            <label key={parameter.id} className="text-xs font-medium text-slate-600">
                                {parameter.label} ({parameter.displayUnit})
                                {parameter.source === "CATALOG_DEFAULT" || parameter.source === "CONTRACTOR_PROFILE"
                                    ? <span className="ml-1 font-normal text-slate-500">· kivitelezői alapérték</span>
                                    : null}
                                <input
                                    type="number" min="0" step="any"
                                    value={parameterValues[parameter.id] ?? ""}
                                    onChange={(event) => setParameterValues((current) => ({
                                        ...current, [parameter.id]: event.target.value,
                                    }))}
                                    disabled={busy}
                                    className="mt-1 w-full rounded-lg border border-slate-200 px-2.5 py-2 text-sm"
                                />
                                {parameter.required && !parameterValues[parameter.id]
                                    && <span className="mt-1 block text-amber-800">Szükséges adat</span>}
                            </label>
                        ))}
                    </div>
                    {preview.issues.map((issue, index) => (
                        <p key={`${issue.code}-${index}`} className="text-xs text-amber-800">{issue.message}</p>
                    ))}
                </>
            )}
            <Button
                type="button"
                variant="secondary"
                disabled={busy || loadingPreview || !selected || !preview || preview.calculationStatus === "INVALID"}
                onClick={() => {
                    if (!selected || !preview) return;
                    const parameters = preview.parameters
                        .filter((parameter) => parameter.editable && parameterValues[parameter.id] !== "")
                        .map((parameter) => ({
                            id: parameter.id,
                            value: Number(parameterValues[parameter.id]),
                            unit: parameter.displayUnit,
                        }));
                    onAdd(work.workId, selected.id, unmappedId ?? null, parameters);
                }}
            >
                Tétel hozzárendelése
            </Button>
        </div>
    );
}

export function DraftAnalysisPanel({
                                       emailId,
                                       draftId,
                                       clientName,
                                       additionalNotes,
                                       includeAdditionalNotes,
                                       coverageItems,
                                       coverageWarnings,
                                       savedCoverageDecisionId,
                                       lineItems,
                                       quoteSnapshot,
                                       catalogItems,
                                       busy,
                                       notesDirty,
                                       notesSaving,
                                       saveSuccess,
                                       analysisFresh,
                                       quoteSetupStatus,
                                       quoteSetupError,
                                       onAnalyze,
                                       onCreateManualDraft,
                                       onSaveAdditionalNotes,
                                       onClientNameChange,
                                       onAdditionalNotesChange,
                                       onIncludeAdditionalNotesChange,
                                       onSetWorkDecision,
                                       onApproveEstimate,
                                       onAcknowledgeWarning,
                                       onAddCatalogLine,
                                       onResolveClarification,
                                   }: Props) {
    const [clarificationValues, setClarificationValues] =
        useState<Record<string, ClarificationInputState>>({});
    const [expandedQuoteReviews, setExpandedQuoteReviews] = useState<Record<number, boolean>>({});
    const notesId = `additional-notes-${emailId}`;
    const includeNotesId = `include-additional-notes-${emailId}`;
    const clientNameId = `client-name-${emailId}`;
    const setupReady = quoteSetupStatus?.quoteGenerationEnabled === true;
    const showCompanySetupLink = Boolean(quoteSetupError)
        || quoteSetupStatus?.missingRequirements.includes("COMPANY_PROFILE") === true;
    const showCatalogSetupLink = Boolean(quoteSetupError)
        || quoteSetupStatus?.missingRequirements.includes("CATALOG") === true;
    const clarificationQuestions = quoteSnapshot?.workItems.flatMap((work) => work.clarificationQuestions) ?? [];
    const clarificationsComplete = clarificationQuestions.every((question) => question.status === "ANSWERED");
    const canCollapseQuoteReview = analysisFresh
        && clarificationQuestions.length > 0
        && clarificationsComplete;
    const quoteReviewExpanded = canCollapseQuoteReview
        ? expandedQuoteReviews[emailId] === true
        : true;
    const readyWorkCount = coverageItems.filter((work) =>
        work.status === "INCLUDED" && work.calculationStatus !== "ESTIMATE").length;
    const estimateCount = coverageItems.filter((work) => work.calculationStatus === "ESTIMATE").length;
    const pendingWorkCount = coverageItems.filter((work) =>
        work.status === "MISSING"
        || (work.status === "NEEDS_REVIEW" && work.calculationStatus !== "ESTIMATE")).length;

    return (
        <section id="draft-analysis"
                 className="scroll-mt-24 rounded-2xl border border-slate-200 bg-white p-5 shadow-sm shadow-slate-900/[0.02] sm:p-6">
            <div className="flex flex-wrap items-start justify-between gap-4">
                <div>
                    <p className="text-xs font-semibold uppercase tracking-wide text-brand-700">AI-elemzés</p>
                    <h2 className="mt-1 text-lg font-semibold text-slate-900">
                        {draftId ? "Ajánlat előkészítése" : "Szöveg elemzése"}
                    </h2>
                    <p className="mt-1 text-sm text-slate-500">
                        Mira a levél és az árjegyzék alapján javasol tételeket.
                    </p>
                </div>
                <div className="flex flex-wrap gap-2">
                    <Button onClick={onAnalyze} disabled={busy}>
                        {busy ? "Folyamatban…" : draftId ? "Újraelemzés" : "AI-elemzés indítása"}
                    </Button>
                    <Button type="button" variant="secondary" onClick={onCreateManualDraft} disabled={busy}>
                        {draftId ? "Új kézi ajánlat" : "Kézi ajánlat AI nélkül"}
                    </Button>
                </div>
            </div>

            {!setupReady && (
                <div
                    role={quoteSetupError ? "alert" : "status"}
                    className="mt-4 rounded-xl border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-950"
                >
                    <p>
                        {quoteSetupError
                            ? `A beállítások ellenőrzése nem sikerült: ${quoteSetupError}`
                            : quoteSetupStatus
                                ? "A használható árjegyzék az AI-javaslatokhoz kell. Kézi tételekkel katalógus nélkül is készíthetsz ajánlatot; a PDF-hez a céges adatok szükségesek."
                                : "Az ajánlatkészítési beállítások ellenőrzése folyamatban…"}
                    </p>
                    {(showCompanySetupLink || showCatalogSetupLink) && (
                        <div className="mt-2 flex flex-col items-start gap-2">
                            {showCompanySetupLink && (
                                <Link
                                    className="font-semibold underline underline-offset-2"
                                    href="/dashboard/settings/company"
                                >
                                    Céges adatok kitöltése
                                </Link>
                            )}
                            {showCatalogSetupLink && (
                                <Link
                                    className="font-semibold underline underline-offset-2"
                                    href="/dashboard/settings/catalog"
                                >
                                    Használható árjegyzék létrehozása
                                </Link>
                            )}
                        </div>
                    )}
                    {quoteSetupError && (
                        <p className="mt-1 text-xs">
                            Kézi ajánlatot ettől függetlenül indíthatsz. A PDF elkészítéséhez a céges adatoknak
                            érvényesnek kell lenniük.
                        </p>
                    )}
                </div>
            )}

            <div className="mt-5 grid gap-4 sm:grid-cols-2">
                <div className="sm:col-span-2">
                    <label htmlFor={notesId} className="mb-2 block text-sm font-medium text-slate-700">
                        Kiegészítés telefonos vagy helyszíni egyeztetés alapján:
                    </label>
                    <textarea
                        id={notesId}
                        rows={3}
                        value={additionalNotes}
                        onChange={(event) => onAdditionalNotesChange(event.target.value)}
                        disabled={busy}
                        className="w-full resize-y rounded-xl border border-slate-200 bg-white px-3 py-2.5 text-sm text-slate-800 outline-none transition placeholder:text-slate-400 focus:border-brand-300 focus:ring-4 focus:ring-brand-500/10 disabled:bg-slate-50"
                        placeholder="Például: telefonon egyeztettük a bontást is, a terület 35 m²."
                    />
                    <div className="mt-1.5 flex flex-wrap items-center justify-between gap-2">
                        <p className="text-xs text-slate-500">
                            Mira az elemzéskor figyelembe veszi ezt a szöveget.
                        </p>
                        <Button
                            type="button"
                            variant="secondary"
                            onClick={onSaveAdditionalNotes}
                            disabled={busy || !notesDirty}
                        >
                            {notesSaving
                                ? "Mentés…"
                                : draftId ? "Módosítások mentése" : "Kiegészítés mentése"}
                        </Button>
                    </div>
                    {saveSuccess && (
                        <p role="status" className="mt-2 text-xs font-medium text-emerald-700">
                            {saveSuccess}
                        </p>
                    )}
                    {draftId && (
                        <label htmlFor={includeNotesId}
                               className="mt-3 flex items-start gap-2.5 text-sm text-slate-700">
                            <input
                                id={includeNotesId}
                                type="checkbox"
                                checked={includeAdditionalNotes}
                                onChange={(event) => onIncludeAdditionalNotesChange(event.target.checked)}
                                disabled={busy || !additionalNotes.trim()}
                                className="mt-0.5 h-4 w-4 rounded border-slate-300 text-brand-600 focus:ring-brand-500 disabled:cursor-not-allowed disabled:opacity-50"
                            />
                            <span>
                                        <span className="block">Jelenjen meg a kiegészítés az ajánlatban</span>
                                {/*{!additionalNotes.trim() && (*/}
                                {/*    <span className="mt-1 block text-xs text-slate-500">*/}
                                {/*        A kapcsoláshoz előbb írj kiegészítő szöveget.*/}
                                {/*    </span>*/}
                                {/*)}*/}
                                    </span>
                        </label>
                    )}
                </div>
                {draftId && (
                    <div>
                        <label htmlFor={clientNameId} className="mb-2 block text-sm font-medium text-slate-700">
                            Ügyfél neve
                        </label>
                        <input
                            id={clientNameId}
                            value={clientName}
                            onChange={(event) => onClientNameChange(event.target.value)}
                            disabled={busy}
                            className="w-full rounded-xl border border-slate-200 bg-white px-3 py-2.5 text-sm text-slate-800 outline-none transition focus:border-brand-300 focus:ring-4 focus:ring-brand-500/10 disabled:bg-slate-50"
                            placeholder="Ügyfél neve"
                        />
                    </div>
                )}
            </div>

            {draftId && (!analysisFresh || coverageItems.length > 0 || coverageWarnings.length > 0) && (
                <section id="quote-coverage"
                         className="mt-5 scroll-mt-24 rounded-xl border border-amber-200 bg-amber-50/70 p-4">
                    <div className="flex flex-wrap items-start justify-between gap-2">
                        <div>
                            <div className="flex flex-wrap items-baseline gap-x-2 gap-y-1">
                                <h3 className="text-sm font-semibold text-amber-950">Ajánlat ellenőrzése - Mira
                                    bizonytalan ezekben – ellenőrizd!</h3>
                            </div>
                            <p className="mt-1 text-xs text-amber-900">
                                {readyWorkCount} kész
                                {" · "}
                                {estimateCount} becslés ellenőrizendő
                                {" · "}
                                {pendingWorkCount} egyéb teendő
                            </p>
                        </div>
                        <div className="flex flex-wrap items-center justify-end gap-2">
                            {!analysisFresh && (
                                <div
                                    className="rounded-lg border border-amber-300 bg-white px-3 py-2 text-xs font-semibold text-amber-900">
                                    A kiegészítő információk változtak. Indíts újraelemzést az ellenőrzés frissítéséhez.
                                </div>
                            )}
                            {canCollapseQuoteReview && (
                                <Button
                                    type="button"
                                    variant="secondary"
                                    aria-expanded={quoteReviewExpanded}
                                    onClick={() => setExpandedQuoteReviews((current) => ({
                                        ...current,
                                        [emailId]: !quoteReviewExpanded,
                                    }))}
                                >
                                    {quoteReviewExpanded ? "Összecsukás" : "Módosítás"}
                                </Button>
                            )}
                        </div>
                    </div>

                    {quoteReviewExpanded && (
                        <>
                            {coverageItems.length > 0 && (
                                <ul className="mt-3 space-y-3">
                                    {coverageItems.map((work) => {
                                        const snapshotWork = quoteSnapshot?.workItems.find(
                                            (candidate) => candidate.workId === work.workId,
                                        );
                                        const questionsByTarget = new Map<string, ClarificationQuestion>();
                                        (snapshotWork?.clarificationQuestions ?? []).forEach((question) => {
                                            const key = `${question.parameterId}|${question.unit}`;
                                            const existing = questionsByTarget.get(key);
                                            if (!existing || (existing.status === "ANSWERED" && question.status !== "ANSWERED")) {
                                                questionsByTarget.set(key, question);
                                            }
                                        });
                                        const clarificationQuestions = Array.from(questionsByTarget.values());
                                        const clarificationsAnswered = clarificationQuestions.length > 0
                                            && clarificationQuestions.every((question) => question.status === "ANSWERED");
                                        const relatedQuoteLines = quoteSnapshot?.lineItems.filter(
                                            (candidate) => candidate.workId === work.workId,
                                        ) ?? [];
                                        const relatedLineDetails = relatedQuoteLines.flatMap((quoteLine) => {
                                            const lineItem = lineItems.find(
                                                (candidate) => candidate.lineItemId === quoteLine.lineItemId,
                                            );
                                            if (!lineItem) return [];
                                            return [{
                                                lineId: quoteLine.lineItemId,
                                                name: lineItem.name,
                                                quantity: lineItem.quantity,
                                                unit: lineItem.unit,
                                                subtotal: quoteLine.netLineTotal ?? lineItem.subtotal,
                                                chargeable: quoteLine.chargeable,
                                            }];
                                        });
                                        const estimateLine = relatedQuoteLines.find((quoteLine) =>
                                            quoteLine.calculationResult.status === "ESTIMATE"
                                            && quoteLine.chargeable
                                            && lineItems.some((candidate) =>
                                                candidate.lineItemId === quoteLine.lineItemId));
                                        const calculationIssueDetails = Array.from(new Set(relatedQuoteLines.flatMap((line) => [
                                            ...line.calculationResult.issues.map((issue) => {
                                                const reference = issue.reference;
                                                const referencesInput = reference !== null
                                                    && line.calculationPlan?.inputs.some((input) => input.id === reference);
                                                return reference !== null && referencesInput
                                                    ? `${parameterLabel(reference)}: ${issue.message}`
                                                    : issue.message;
                                            }),
                                            ...(line.calculationPlan?.reviewReasons ?? []),
                                            ...(line.calculationResult.status === "ESTIMATE"
                                                ? line.assumptions.map((assumption) =>
                                                    `Ellenőrizendő feltételezés: ${assumption}`)
                                                : []),
                                        ]).filter((detail) => detail.trim().length > 0)));
                                        const statusLabel = work.status === "INCLUDED"
                                            ? work.userConfirmed ? "Jóváhagyva – szerepel az ajánlatban" : "Mira talált hozzá egy ajánlati tételt – ellenőrizd"
                                            : work.status === "MISSING"
                                                ? "Hiányzik"
                                                : work.status === "EXCLUDED"
                                                    ? "Tudatosan kihagyva"
                                                    : clarificationsAnswered
                                                        ? work.calculationStatus === "ESTIMATE"
                                                            ? "Pontosítás rögzítve – a becslést külön jóvá kell hagyni"
                                                            : work.calculationStatus === "VALID"
                                                                ? "Pontosítva – ajánlati döntés szükséges"
                                                                : null
                                                        : work.recognitionStatus === "NEEDS_REVIEW"
                                                            && work.linkedLineItemId !== null
                                                            && work.calculationStatus === "VALID"
                                                            ? "Az AI-javaslat felülbírálható"
                                                        : "Ellenőrzést igényel";
                                        const canConfirmWork = work.linkedLineItemId !== null
                                            && (work.recognitionStatus === "MAPPED"
                                                || work.recognitionStatus === "NEEDS_REVIEW")
                                            && work.calculationStatus === "VALID"
                                            && (work.status === "NEEDS_REVIEW"
                                                || (work.status === "INCLUDED" && !work.userConfirmed));
                                        return (
                                            <li key={work.workId}
                                                className="rounded-lg border border-amber-100 bg-white p-3">
                                                <div className="flex flex-wrap items-start justify-between gap-2">
                                                    <div className="min-w-0">
                                                        <p className="break-words text-sm font-semibold text-slate-900">{capitalizeFirstLetter(work.name)}</p>
                                                        {hasDistinctExplanation(work.name, work.explanation) && (
                                                            <p className="mt-1 text-sm text-slate-600">{work.explanation}</p>
                                                        )}
                                                        {work.quantity !== null && work.quantity > 0 && work.unit && (
                                                            <p className="mt-1 text-xs text-slate-500">
                                                                Mennyiség: {work.quantity} {work.unit}
                                                            </p>
                                                        )}
                                                        {relatedLineDetails.length > 0 && (
                                                            <p className="mt-1 text-xs text-slate-500">
                                                                Ajánlati
                                                                sorok: {relatedLineDetails.map((line, index) => (
                                                                <span key={line.lineId}>
                                                                {index > 0 ? ", " : ""}
                                                                    <a
                                                                        href={`#quote-line-${line.lineId}`}
                                                                        className="font-medium text-brand-700 underline underline-offset-2"
                                                                    >
                                                                {line.name} – szerkesztés
                                                                </a>
                                                                    {line.quantity !== null
                                                                        ? ` · ${new Intl.NumberFormat("hu-HU", {
                                                                            maximumFractionDigits: 2,
                                                                        }).format(line.quantity)} ${line.unit}`
                                                                        : ""}
                                                                    {line.chargeable && line.subtotal !== null
                                                                        ? ` · nettó ${new Intl.NumberFormat("hu-HU", {
                                                                            maximumFractionDigits: 0,
                                                                        }).format(line.subtotal)} Ft`
                                                                        : line.chargeable
                                                                            ? " · a nettó sorösszeg még nem számítható ki"
                                                                            : " · nem terheli az ajánlatot"}
                                                            </span>
                                                            ))}
                                                            </p>
                                                        )}
                                                        {work.calculationStatus
                                                            && work.calculationStatus !== "VALID" && (
                                                                <details className="mt-2 text-xs text-slate-600">
                                                                    <summary className="cursor-pointer font-medium text-slate-700">
                                                                        Miért?
                                                                    </summary>
                                                                    <div className="mt-2 rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-amber-900">
                                                                        <p className="font-semibold">A kalkuláció ellenőrzésének oka:</p>
                                                                        {calculationIssueDetails.length > 0 ? (
                                                                            <ul className="mt-1 list-disc space-y-1 pl-4">
                                                                                {calculationIssueDetails.map((detail) => (
                                                                                    <li key={detail}>{detail}</li>
                                                                                ))}
                                                                            </ul>
                                                                        ) : (
                                                                            <p className="mt-1">
                                                                                {work.calculationStatus === "ESTIMATE"
                                                                                    ? "A becslést jóvá kell hagyni."
                                                                                    : work.calculationStatus === "NEEDS_INPUT"
                                                                                        ? "A számításhoz szükséges adat még hiányzik."
                                                                                        : work.calculationStatus === "INVALID"
                                                                                            ? "A kalkuláció bemenete vagy művelete érvénytelen."
                                                                                            : "A számítási feltételezést ellenőrizni kell."}
                                                                            </p>
                                                                        )}
                                                                    </div>
                                                                </details>
                                                            )}
                                                        {work.status !== "EXCLUDED"
                                                            && work.calculationStatus === "ESTIMATE"
                                                            && estimateLine && (
                                                                <p className="mt-2 text-xs font-medium text-amber-900">
                                                                    A becslés elfogadásával ez a munka bekerül az
                                                                    ajánlatba.
                                                                </p>
                                                            )}
                                                        {clarificationQuestions.length > 0 && (
                                                            <div className="mt-3 space-y-2">
                                                                <p className="text-xs font-semibold text-slate-700">
                                                                    {clarificationsAnswered
                                                                        ? "Pontosítások"
                                                                        : "Kérlek, pontosítsd az alábbiakat"}
                                                                </p>
                                                                <div className="space-y-2">
                                                                    {clarificationQuestions.map((question) => {
                                                                        const matchingLines = quoteSnapshot?.lineItems.filter(
                                                                            (candidate) => candidate.workId === work.workId,
                                                                        ) ?? [];
                                                                        const matchingInputs = matchingLines.map((candidate) => ({
                                                                            line: candidate,
                                                                            input: candidate.calculationPlan?.inputs.find((input) =>
                                                                                input.id === question.parameterId
                                                                                && input.unit === question.unit),
                                                                        })).filter((candidate) => candidate.input !== undefined);
                                                                        const hasConsistentEstimate = matchingInputs.length > 0
                                                                            && matchingInputs.every(({input}) =>
                                                                                input?.source === "AI_ASSUMPTION"
                                                                                && input.value !== null
                                                                                && !input.approved)
                                                                            && new Set(matchingInputs.map(({input}) =>
                                                                                input?.value)).size === 1;
                                                                        const suggestedEstimate = hasConsistentEstimate
                                                                            ? matchingInputs[0]?.input?.value ?? null
                                                                            : null;
                                                                        const savedValue = matchingInputs.find(({input}) =>
                                                                            input?.value !== null)?.input?.value ?? null;
                                                                        const canAcceptEstimate = suggestedEstimate !== null
                                                                            && matchingInputs.every(({
                                                                                                         line: targetLine,
                                                                                                         input
                                                                                                     }) => {
                                                                                const pendingEstimates = targetLine.calculationPlan?.inputs
                                                                                    .filter((candidate) =>
                                                                                        candidate.source === "AI_ASSUMPTION"
                                                                                        && (candidate.value === null
                                                                                            || !candidate.approved)) ?? [];
                                                                                return targetLine.assumptions.length === 0
                                                                                    && pendingEstimates.length === 1;
                                                                            });
                                                                        const clarificationInput = clarificationValues[question.clarificationId];
                                                                        const value = clarificationInput?.touched
                                                                            ? clarificationInput.value
                                                                            : suggestedEstimate !== null
                                                                                ? String(suggestedEstimate)
                                                                                : savedValue === null ? "" : String(savedValue);
                                                                        const numericValue = value.trim() === "" ? null : Number(value);
                                                                        const acceptsSuggestedEstimate = canAcceptEstimate
                                                                            && suggestedEstimate !== null
                                                                            && numericValue === suggestedEstimate;
                                                                        const answeredValue = savedValue === null ? null : Number(savedValue);
                                                                        const answerUnchanged = question.status === "ANSWERED"
                                                                            && numericValue === answeredValue;
                                                                        const excluded = work.status === "EXCLUDED";
                                                                        return (
                                                                            <div key={question.clarificationId}
                                                                                 className="rounded-lg border border-sky-100 bg-sky-50/60 p-3">
                                                                                <p className="text-sm text-slate-800">{question.question}</p>
                                                                                {question.status === "ANSWERED" ? (
                                                                                    <p className="mt-1 text-xs font-medium text-emerald-700">
                                                                                        Megválaszolva
                                                                                    </p>
                                                                                ) : question.status === "SITE_VISIT_REQUIRED" ? (
                                                                                    <p className="mt-1 text-xs font-medium text-amber-800">
                                                                                        Helyszíni felmérés szükséges; az
                                                                                        ajánlat addig nem
                                                                                        véglegesíthető.
                                                                                    </p>
                                                                                ) : null}
                                                                                {!excluded && (
                                                                                    <div
                                                                                        className="mt-2 flex flex-wrap items-end gap-2">
                                                                                        <label
                                                                                            className="min-w-40 flex-1 text-xs font-medium text-slate-600">
                                                                                            {question.status === "ANSWERED"
                                                                                                ? `Megadott érték (${question.unit})`
                                                                                                : suggestedEstimate === null
                                                                                                    ? `Megadott érték (${question.unit})`
                                                                                                    : `AI-becslés, ellenőrizd (${question.unit})`}
                                                                                            <input
                                                                                                type="number"
                                                                                                min="0"
                                                                                                step="any"
                                                                                                value={value}
                                                                                                disabled={busy}
                                                                                                onChange={(event) => setClarificationValues((current) => ({
                                                                                                    ...current,
                                                                                                    [question.clarificationId]: {
                                                                                                        value: event.target.value,
                                                                                                        touched: true,
                                                                                                    },
                                                                                                }))}
                                                                                                className="mt-1 w-full rounded-lg border border-slate-200 bg-white px-2.5 py-2 text-sm"
                                                                                            />
                                                                                        </label>
                                                                                        <Button
                                                                                            type="button"
                                                                                            variant="secondary"
                                                                                            disabled={busy || numericValue === null
                                                                                                || !Number.isFinite(numericValue) || numericValue < 0
                                                                                                || answerUnchanged}
                                                                                            onClick={() => {
                                                                                                if (numericValue === null) return;
                                                                                                if (acceptsSuggestedEstimate) {
                                                                                                    onResolveClarification(
                                                                                                        question.clarificationId, "ACCEPT_ESTIMATE");
                                                                                                } else {
                                                                                                    onResolveClarification(
                                                                                                        question.clarificationId,
                                                                                                        "PROVIDE_VALUE", numericValue);
                                                                                                }
                                                                                            }}
                                                                                        >
                                                                                            {question.status === "ANSWERED" ? "Válasz mentése" : "Érték mentése"}
                                                                                        </Button>
                                                                                        {question.status !== "ANSWERED" && (
                                                                                            <Button
                                                                                                type="button"
                                                                                                variant="ghost"
                                                                                                disabled={busy}
                                                                                                onClick={() => onResolveClarification(
                                                                                                    question.clarificationId, "SITE_VISIT_REQUIRED")}
                                                                                            >
                                                                                                Helyszíni felmérés
                                                                                                szükséges
                                                                                            </Button>
                                                                                        )}
                                                                                    </div>
                                                                                )}
                                                                            </div>
                                                                        );
                                                                    })}
                                                                </div>
                                                            </div>
                                                        )}
                                                    </div>
                                                    {statusLabel && (
                                                        <span
                                                            className={`shrink-0 rounded-full px-2.5 py-1 text-xs font-semibold ${
                                                                work.status === "INCLUDED"
                                                                    ? "bg-emerald-50 text-emerald-800"
                                                                    : work.status === "EXCLUDED"
                                                                        ? "bg-slate-100 text-slate-700"
                                                                        : "bg-amber-100 text-amber-900"
                                                            }`}>
                                                    {statusLabel}
                                                </span>
                                                    )}
                                                </div>
                                                {work.status !== "EXCLUDED" && (
                                                    <div className="mt-3 flex flex-col gap-2 sm:flex-row sm:flex-wrap">
                                                        {canConfirmWork && (
                                                            <Button
                                                                type="button"
                                                                variant="secondary"
                                                                disabled={busy}
                                                                onClick={() => onSetWorkDecision(
                                                                    work.workId, "INCLUDED", work.linkedLineItemId ?? undefined)}
                                                            >
                                                                Igen, szerepel az ajánlatban
                                                            </Button>
                                                        )}
                                                        {work.recognitionStatus === "UNMAPPED"
                                                        || work.recognitionStatus === "PARTIALLY_MAPPED" ? (
                                                            (quoteSnapshot?.workItems.find((candidate) =>
                                                                candidate.workId === work.workId)?.unmappedLines ?? [])
                                                                .map((unmapped, index) => (
                                                                    <div
                                                                        key={unmapped.unmappedId ?? `${work.workId}-${index}`}
                                                                        className="basis-full rounded-lg bg-amber-50/60 p-3">
                                                                        {unmapped.explanation && (
                                                                            <p className="text-xs text-amber-900">
                                                                                {unmapped.explanation}
                                                                            </p>
                                                                        )}
                                                                        <p className="mt-1 text-xs text-amber-900">
                                                                            {unmapped.reason}
                                                                        </p>
                                                                        {catalogItems.length > 0 ? (
                                                                            <CatalogLineMapper
                                                                                work={work}
                                                                                unmappedId={unmapped.unmappedId}
                                                                                draftId={draftId}
                                                                                catalogItems={catalogItems}
                                                                                busy={busy}
                                                                                onAdd={onAddCatalogLine}
                                                                            />
                                                                        ) : null}
                                                                    </div>
                                                                ))
                                                        ) : null}
                                                        {work.calculationStatus === "ESTIMATE" && estimateLine && (
                                                            <Button
                                                                type="button"
                                                                variant="secondary"
                                                                disabled={busy}
                                                                onClick={() => onApproveEstimate(work.workId)}
                                                            >
                                                                Jóváhagyom a becslést
                                                            </Button>
                                                        )}
                                                        <Button
                                                            type="button"
                                                            variant="secondary"
                                                            disabled={busy}
                                                            onClick={() => onSetWorkDecision(work.workId, "EXCLUDED")}
                                                        >
                                                            Kihagyom ezt a munkát az ajánlatból
                                                        </Button>
                                                        {work.status !== "NEEDS_REVIEW" && (
                                                            <Button
                                                                type="button"
                                                                variant="ghost"
                                                                disabled={busy}
                                                                onClick={() => onSetWorkDecision(work.workId, "NEEDS_REVIEW")}
                                                            >
                                                                Még ellenőrzöm
                                                            </Button>
                                                        )}
                                                    </div>
                                                )}
                                                {work.status === "EXCLUDED" && (
                                                    <Button
                                                        type="button"
                                                        variant="ghost"
                                                        className="mt-2"
                                                        disabled={busy}
                                                        onClick={() => onSetWorkDecision(work.workId, "NEEDS_REVIEW")}
                                                    >
                                                        Döntés visszavonása
                                                    </Button>
                                                )}
                                                {savedCoverageDecisionId === work.workId && (
                                                    <p role="status"
                                                       className="mt-2 text-xs font-medium text-emerald-700">
                                                        Az ellenőrzési döntés mentésre került.
                                                    </p>
                                                )}
                                            </li>
                                        );
                                    })}
                                </ul>
                            )}

                            {coverageWarnings.length > 0 && (
                                <div
                                    className={coverageItems.length > 0 ? "mt-4 border-t border-amber-200 pt-3" : "mt-3"}>
                                    <h4 className="text-sm font-semibold text-amber-950">További ellenőrzések</h4>
                                    <ul className="mt-2 space-y-2">
                                        {coverageWarnings.map((warning) => (
                                            <li key={warning.warningId} className="rounded-lg bg-white p-3">
                                                <div
                                                    className="flex flex-col gap-2 sm:flex-row sm:items-start sm:justify-between">
                                                    <p className="min-w-0 text-sm text-amber-950">{warning.text}</p>
                                                    <Button
                                                        type="button"
                                                        variant={warning.acknowledged ? "ghost" : "secondary"}
                                                        className="shrink-0"
                                                        disabled={busy}
                                                        onClick={() => onAcknowledgeWarning(warning.warningId, !warning.acknowledged)}
                                                    >
                                                        {warning.acknowledged ? "Ellenőrzés visszavonása" : "Ellenőriztem"}
                                                    </Button>
                                                </div>
                                                {savedCoverageDecisionId === warning.warningId && (
                                                    <p role="status"
                                                       className="mt-2 text-xs font-medium text-emerald-700">
                                                        Az ellenőrzési döntés mentésre került.
                                                    </p>
                                                )}
                                            </li>
                                        ))}
                                    </ul>
                                </div>
                            )}
                        </>
                    )}
                </section>
            )}
        </section>
    );
}
