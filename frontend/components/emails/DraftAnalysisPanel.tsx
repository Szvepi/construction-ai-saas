import {useEffect, useState} from "react";
import Link from "next/link";
import {apiFetch} from "@/lib/api";
import type {
    CatalogItem,
    CoverageWorkItem,
    QuoteSetupStatus,
    WorkMappingPreviewResponse,
} from "@/lib/types";
import {Button} from "@/components/ui/Button";

type Props = {
    emailId: number;
    draftId: number | null;
    clientName: string;
    additionalNotes: string;
    includeAdditionalNotes: boolean;
    busy: boolean;
    notesDirty: boolean;
    notesSaving: boolean;
    saveSuccess: string | null;
    quoteSetupStatus: QuoteSetupStatus | null;
    quoteSetupError: string | null;
    onAnalyze: () => void;
    onCreateManualDraft: () => void;
    onSaveAdditionalNotes: () => void;
    onClientNameChange: (value: string) => void;
    onAdditionalNotesChange: (value: string) => void;
    onIncludeAdditionalNotesChange: (value: boolean) => void;
};

export function CatalogLineMapper({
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
                                       busy,
                                       notesDirty,
                                       notesSaving,
                                       saveSuccess,
                                       quoteSetupStatus,
                                       quoteSetupError,
                                       onAnalyze,
                                       onCreateManualDraft,
                                       onSaveAdditionalNotes,
                                       onClientNameChange,
                                       onAdditionalNotesChange,
                                       onIncludeAdditionalNotesChange,
                                   }: Props) {
    const notesId = `additional-notes-${emailId}`;
    const includeNotesId = `include-additional-notes-${emailId}`;
    const clientNameId = `client-name-${emailId}`;
    const setupReady = quoteSetupStatus?.quoteGenerationEnabled === true;
    const showCompanySetupLink = Boolean(quoteSetupError)
        || quoteSetupStatus?.missingRequirements.includes("COMPANY_PROFILE") === true;
    const showCatalogSetupLink = Boolean(quoteSetupError)
        || quoteSetupStatus?.missingRequirements.includes("CATALOG") === true;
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


        </section>
    );
}
