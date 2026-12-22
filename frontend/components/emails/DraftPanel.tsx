"use client";

import {useEffect, useMemo, useRef, useState} from "react";
import {useRouter} from "next/navigation";
import {ApiError, apiFetch, apiFetchBlob} from "@/lib/api";
import type {
    AnalysisResponse,
    CalculationStatus,
    CatalogItem,
    ClarificationAction,
    CoverageResponse,
    CoverageStatus,
    CoverageWarning,
    CoverageWorkItem,
    DraftLineItem,
    DraftQuoteSnapshot,
    EmailDetail,
    GenerateDraftResponse,
    QuoteSetupStatus,
} from "@/lib/types";
import {type DraftAction, DraftActions} from "@/components/emails/DraftActions";
import {DraftAnalysisPanel} from "@/components/emails/DraftAnalysisPanel";
import {QuoteLineItemsEditor} from "@/components/emails/QuoteLineItemsEditor";
import {ConfirmationDialog} from "@/components/ui/ConfirmationDialog";
import type {QuoteProgressData} from "@/components/emails/QuoteProgressBar";

type Props = {
    emailId: number;
    email?: EmailDetail | null;
    onSent: () => void;
    onDirtyChange?: (dirty: boolean) => void;
    onRegisterSave?: (save: (() => Promise<boolean>) | null) => void;
    sourceTextRevision: number;
    onPdfPreviewChange?: (preview: { url: string; draftId: number } | null, scrollToPreview?: boolean) => void;
    onProgressChange?: (progress: QuoteProgressData) => void;
};

type DraftFields = {
    clientName: string;
    additionalNotes: string;
    includeAdditionalNotes: boolean;
    lineItems: DraftLineItem[];
};

const SUPPORTED_CATALOG_UNITS = new Set([
    "mm", "cm", "m", "fm", "folyóméter", "folyometer", "m2", "m²", "m3", "m³",
    "l", "liter", "litre", "m2/l", "m²/l", "db", "darab", "alkalom", "%",
    "percent", "százalék", "szazalek", "scalar", "1", "kg", "h", "óra", "ora",
]);

function snapshot(fields: DraftFields): string {
    return JSON.stringify(fields);
}

function normalizeLineItems(items: DraftLineItem[] | null | undefined): DraftLineItem[] {
    return (items ?? []).map((item) => ({...item}));
}

function hasSupportedCatalogUnit(unit: string): boolean {
    return SUPPORTED_CATALOG_UNITS.has(unit.trim().toLocaleLowerCase("hu-HU"));
}

export function DraftPanel({
                               emailId,
                               email,
                               onSent,
                               onDirtyChange,
                               onRegisterSave,
                               sourceTextRevision,
                               onPdfPreviewChange,
                               onProgressChange,
                           }: Props) {
    const router = useRouter();
    const [draftId, setDraftId] = useState<number | null>(null);
    const [clientName, setClientName] = useState("");
    const [recipientEmail, setRecipientEmail] = useState(email?.customerEmail ?? "");
    const [additionalNotes, setAdditionalNotes] = useState("");
    const [includeAdditionalNotes, setIncludeAdditionalNotes] = useState(false);
    const [vatRegistered, setVatRegistered] = useState(false);
    const [taxRegime, setTaxRegime] = useState<GenerateDraftResponse["taxRegime"]>("AAM");
    const [vatRate, setVatRate] = useState<number | null>(null);
    const [vatAmount, setVatAmount] = useState<number | null>(null);
    const [grossTotal, setGrossTotal] = useState<number | null>(null);
    const [taxConfigurationValid, setTaxConfigurationValid] = useState(true);
    const [draftVersion, setDraftVersion] = useState<number | null>(null);
    const [quoteSnapshot, setQuoteSnapshot] = useState<DraftQuoteSnapshot | null>(null);
    const [catalogItems, setCatalogItems] = useState<CatalogItem[]>([]);
    const [netQuotePrice, setNetQuotePrice] = useState<number | null>(null);
    const [calculationStatus, setCalculationStatus] = useState<CalculationStatus | null>(null);
    const [coverageItems, setCoverageItems] = useState<CoverageWorkItem[]>([]);
    const [coverageWarnings, setCoverageWarnings] = useState<CoverageWarning[]>([]);
    const [analysisFresh, setAnalysisFresh] = useState(true);
    const [quoteEmailSent, setQuoteEmailSent] = useState(false);
    const [confirmationIssues, setConfirmationIssues] = useState<string[] | null>(null);
    const [confirmationFingerprint, setConfirmationFingerprint] = useState<string | null>(null);
    const [analysisConfirmationOpen, setAnalysisConfirmationOpen] = useState(false);
    const [manualDraftConfirmationOpen, setManualDraftConfirmationOpen] = useState(false);
    const [sendConfirmationOpen, setSendConfirmationOpen] = useState(false);
    const [lineItems, setLineItems] = useState<DraftLineItem[]>([]);
    const [body, setBody] = useState("");
    const [pdfUrl, setPdfUrl] = useState<string | null>(null);
    const scrollToPdfPreviewOnUpdate = useRef(false);
    const [busyAction, setBusyAction] = useState<DraftAction>(null);
    const [error, setError] = useState<string | null>(null);
    const [versionConflict, setVersionConflict] = useState(false);
    const [saveSuccess, setSaveSuccess] = useState<string | null>(null);
    const [savedCoverageDecisionId, setSavedCoverageDecisionId] = useState<string | null>(null);
    const [previewGenerated, setPreviewGenerated] = useState(false);
    const [savedSnapshot, setSavedSnapshot] = useState<string | null>(null);
    const [quoteSetupStatus, setQuoteSetupStatus] = useState<QuoteSetupStatus | null>(null);
    const [quoteSetupError, setQuoteSetupError] = useState<string | null>(null);
    const savePendingChangesRef = useRef<() => Promise<boolean>>(async () => false);

    useEffect(() => {
        let active = true;
        const loadQuoteSetup = async () => {
            setQuoteSetupStatus(null);
            setQuoteSetupError(null);
            try {
                const status = await apiFetch<QuoteSetupStatus>("/api/quote-setup");
                if (active) setQuoteSetupStatus(status);
            } catch (err) {
                if (!active) return;
                if (err instanceof ApiError && err.status === 401) {
                    router.push("/auth/login");
                    return;
                }
                setQuoteSetupError(err instanceof ApiError
                    ? err.message
                    : "Az ajánlatkészítési beállítások ellenőrzése sikertelen.");
            }
        };
        void loadQuoteSetup();
        window.addEventListener("focus", loadQuoteSetup);
        return () => {
            active = false;
            window.removeEventListener("focus", loadQuoteSetup);
        };
    }, [router]);

    const currentSnapshot = useMemo(() => snapshot({
        clientName,
        additionalNotes,
        includeAdditionalNotes,
        lineItems,
    }), [clientName, additionalNotes, includeAdditionalNotes, lineItems]);
    const isDirty = savedSnapshot !== null && currentSnapshot !== savedSnapshot;
    const excludedWorkIds = useMemo(
        () => new Set(coverageItems.filter((work) => work.status === "EXCLUDED").map((work) => work.workId)),
        [coverageItems],
    );
    const displayedQuoteLineIds = useMemo(
        () => new Set(lineItems.map((item) => item.lineItemId)
            .filter((lineItemId): lineItemId is string => Boolean(lineItemId))),
        [lineItems],
    );
    const coverageItemsForReview = useMemo(() => coverageItems.filter((work) => {
        if (work.status === "EXCLUDED") {
            return true;
        }

        const snapshotWork = quoteSnapshot?.workItems.find((item) => item.workId === work.workId);
        const hasOpenClarification = snapshotWork?.clarificationQuestions
            .some((question) => question.status !== "ANSWERED") ?? false;
        const hasUnmappedLineToMap = catalogItems.length > 0
            && (snapshotWork?.unmappedLines.length ?? 0) > 0;
        const hasVisibleQuoteLine = quoteSnapshot?.lineItems.some((line) =>
            line.workId === work.workId && displayedQuoteLineIds.has(line.lineItemId)) ?? false;
        const canConfirmWork = work.linkedLineItemId !== null
            && (work.recognitionStatus === "MAPPED"
                || work.recognitionStatus === "NEEDS_REVIEW")
            && work.calculationStatus === "VALID"
            && (work.status === "NEEDS_REVIEW"
                || (work.status === "INCLUDED" && !work.userConfirmed));

        return hasOpenClarification || hasUnmappedLineToMap || hasVisibleQuoteLine || canConfirmWork;
    }), [catalogItems.length, coverageItems, displayedQuoteLineIds, quoteSnapshot]);
    const openClarificationCount = (quoteSnapshot?.workItems ?? [])
        .filter((work) => !excludedWorkIds.has(work.workId))
        .reduce((count, work) => count + work.clarificationQuestions
            .filter((question) => question.status !== "ANSWERED").length, 0);
    const hasPendingAiRecommendations = Boolean(quoteSnapshot?.workItems.some((work) =>
        !work.explicitlyRequested && work.recognitionStatus === "NEEDS_REVIEW"));

    function invalidatePreview() {
        setPreviewGenerated(false);
    }

    useEffect(() => {
        onDirtyChange?.(isDirty);
    }, [isDirty, onDirtyChange]);

    useEffect(() => {
        if (sourceTextRevision === 0) return;
        setAnalysisFresh(false);
        setPreviewGenerated(false);
        setBody("");
        setPdfUrl(null);
    }, [sourceTextRevision]);

    useEffect(() => {
        const unresolvedWorkCount = coverageItemsForReview.filter((work) =>
            work.status !== "INCLUDED" && work.status !== "EXCLUDED").length;
        const unacknowledgedWarningCount = coverageWarnings.filter((warning) => !warning.acknowledged).length;
        const quoteReady = Boolean(
            draftId
            && lineItems.length > 0
            && calculationStatus === "VALID"
            && taxConfigurationValid,
        );

        onProgressChange?.({
            analysisComplete: draftId !== null,
            analysisFresh,
            unresolvedWorkCount,
            unacknowledgedWarningCount,
            openClarificationCount,
            lineItemCount: lineItems.length,
            quoteReady,
            previewReady: Boolean(previewGenerated && pdfUrl && !isDirty),
            quoteEmailSent,
        });
    }, [
        analysisFresh,
        coverageItems,
        coverageItemsForReview,
        coverageWarnings,
        calculationStatus,
        draftId,
        hasPendingAiRecommendations,
        quoteEmailSent,
        openClarificationCount,
        isDirty,
        lineItems.length,
        netQuotePrice,
        onProgressChange,
        pdfUrl,
        previewGenerated,
        taxConfigurationValid,
    ]);

    useEffect(() => {
        let active = true;
        if (!draftId) {
            setCatalogItems([]);
            return () => {
                active = false;
            };
        }
        apiFetch<CatalogItem[]>("/api/catalog")
            .then((items) => {
                if (active) setCatalogItems(items.filter((item) =>
                    item.name.trim() !== "" && item.netSellingUnitPrice > 0
                    && hasSupportedCatalogUnit(item.unit)));
            })
            .catch((err) => {
                if (active) setError(err instanceof ApiError ? err.message : "A katalógus betöltése sikertelen.");
            });
        return () => {
            active = false;
        };
    }, [draftId]);

    useEffect(() => {
        let active = true;
        const currentEmail = email;

        if (currentEmail?.draftEmail) {
            const items = normalizeLineItems(currentEmail.draftEmail.lineItems);
            const initialFields: DraftFields = {
                clientName: currentEmail.draftEmail.clientName ?? "",
                additionalNotes: currentEmail.draftEmail.additionalNotes ?? "",
                includeAdditionalNotes: currentEmail.draftEmail.includeAdditionalNotes ?? false,
                lineItems: items,
            };
            setDraftId(currentEmail.draftEmail.draftId);
            setBody(currentEmail.draftEmail.draftBody);
            invalidatePreview();
            setPdfUrl(null);
            setClientName(initialFields.clientName);
            setAdditionalNotes(initialFields.additionalNotes);
            setIncludeAdditionalNotes(initialFields.includeAdditionalNotes);
            setVatRegistered(currentEmail.draftEmail.vatRegistered ?? false);
            setTaxRegime(currentEmail.draftEmail.taxRegime ?? "AAM");
            setVatRate(currentEmail.draftEmail.vatRate ?? null);
            setVatAmount(currentEmail.draftEmail.vatAmount ?? null);
            setGrossTotal(currentEmail.draftEmail.grossQuotePrice ?? null);
            setTaxConfigurationValid(currentEmail.draftEmail.taxConfigurationValid ?? true);
            setDraftVersion(currentEmail.draftEmail.draftVersion ?? null);
            setQuoteSnapshot(currentEmail.draftEmail.quoteSnapshot ?? null);
            setNetQuotePrice(currentEmail.draftEmail.netQuotePrice ?? null);
            setCalculationStatus(currentEmail.draftEmail.calculationStatus ?? null);
            setCoverageItems(currentEmail.draftEmail.coverageItems ?? []);
            setCoverageWarnings(currentEmail.draftEmail.coverageWarnings ?? []);
            setAnalysisFresh(currentEmail.draftEmail.analysisFresh ?? true);
            setQuoteEmailSent(currentEmail.draftEmail.quoteEmailSent ?? false);
            setLineItems(items);
            setSavedSnapshot(snapshot(initialFields));
            if (currentEmail.draftEmail.draftBody) {
                apiFetchBlob(`/api/drafts/${currentEmail.draftEmail.draftId}/pdf`)
                    .then((blob) => {
                        if (!active) return;
                        setPdfUrl(URL.createObjectURL(blob));
                        setPreviewGenerated(true);
                    })
                    .catch((err) => {
                        if (!active) return;
                        if (err instanceof ApiError && err.status === 401) {
                            window.location.assign("/auth/login");
                            return;
                        }
                        setError(err instanceof ApiError ? err.message : "A PDF-előnézet betöltése sikertelen.");
                    });
            }
        } else {
            const emptyFields: DraftFields = {
                clientName: "",
                additionalNotes: currentEmail?.additionalNotes ?? "",
                includeAdditionalNotes: false,
                lineItems: [],
            };
            setDraftId(null);
            setBody("");
            setPdfUrl(null);
            invalidatePreview();
            setClientName(emptyFields.clientName);
            setAdditionalNotes(emptyFields.additionalNotes);
            setIncludeAdditionalNotes(emptyFields.includeAdditionalNotes);
            setVatRegistered(false);
            setTaxRegime("AAM");
            setVatRate(null);
            setVatAmount(null);
            setGrossTotal(null);
            setTaxConfigurationValid(true);
            setDraftVersion(null);
            setQuoteSnapshot(null);
            setNetQuotePrice(null);
            setCalculationStatus(null);
            setCoverageItems([]);
            setCoverageWarnings([]);
            setAnalysisFresh(true);
            setQuoteEmailSent(false);
            setLineItems([]);
            setSavedSnapshot(snapshot(emptyFields));
        }
        setManualDraftConfirmationOpen(false);
        setError(null);
        setSaveSuccess(null);
        setSavedCoverageDecisionId(null);
        return () => {
            active = false;
        };
    }, [email]);

    useEffect(() => () => {
        if (pdfUrl) URL.revokeObjectURL(pdfUrl);
    }, [pdfUrl]);

    useEffect(() => {
        onPdfPreviewChange?.(
            body && previewGenerated && pdfUrl && draftId
                ? {url: pdfUrl, draftId}
                : null,
            scrollToPdfPreviewOnUpdate.current,
        );
        scrollToPdfPreviewOnUpdate.current = false;
    }, [body, draftId, onPdfPreviewChange, pdfUrl, previewGenerated]);

    const total = useMemo(
        () => isDirty
            ? lineItems.reduce((sum, item) => sum + (item.subtotal ?? 0), 0)
            : netQuotePrice,
        [isDirty, lineItems, netQuotePrice],
    );
    const displayedVatAmount = useMemo(() => {
        if (!isDirty) return vatAmount;
        if (taxRegime === "AAM") return 0;
        if (taxRegime !== "VAT_REGISTERED" || vatRate == null || !Number.isFinite(vatRate)
            || vatRate <= 0 || vatRate > 100) {
            return null;
        }
        return lineItems.reduce((sum, item) => item.subtotal == null
            ? sum
            : sum + Math.round(item.subtotal * vatRate / 100), 0);
    }, [isDirty, lineItems, taxRegime, vatAmount, vatRate]);
    const displayedGrossTotal = useMemo(() => {
        if (!isDirty) return grossTotal;
        if (taxRegime === "AAM") return total;
        return taxRegime === "VAT_REGISTERED" && total != null && displayedVatAmount != null
            ? total + displayedVatAmount
            : null;
    }, [displayedVatAmount, grossTotal, isDirty, taxRegime, total]);
    const hasOpenClarifications = openClarificationCount > 0;
    const hasUnapprovedEstimate = Boolean(quoteSnapshot?.lineItems.some((line) =>
        line.calculationResult.status === "ESTIMATE" && !excludedWorkIds.has(line.workId)));
    const isQuoteRequest = email?.category === "QUOTE_REQUEST";

    async function analyze() {
        if (draftId) {
            setAnalysisConfirmationOpen(true);
            return;
        }
        await runAnalysis();
    }

    async function runAnalysis() {
        setAnalysisConfirmationOpen(false);
        setBusyAction("analyze");
        setError(null);
        setSaveSuccess(null);
        try {
            const data = await apiFetch<AnalysisResponse>(`/api/drafts/analyze/${emailId}`, {
                method: "POST",
                body: {additionalNotes},
            });
            const items = normalizeLineItems(data.lineItems);
            const fields: DraftFields = {
                clientName: data.clientName ?? "",
                additionalNotes: data.additionalNotes ?? "",
                includeAdditionalNotes: data.includeAdditionalNotes ?? false,
                lineItems: items,
            };
            setDraftId(data.draftId);
            setClientName(fields.clientName);
            setAdditionalNotes(fields.additionalNotes);
            setVatRegistered(data.vatRegistered ?? false);
            setTaxRegime(data.taxRegime ?? "AAM");
            setVatRate(data.vatRate ?? null);
            setVatAmount(data.vatAmount ?? null);
            setGrossTotal(data.grossQuotePrice ?? null);
            setTaxConfigurationValid(data.taxConfigurationValid ?? true);
            setDraftVersion(data.draftVersion ?? null);
            setQuoteSnapshot(data.quoteSnapshot ?? null);
            setNetQuotePrice(data.netQuotePrice ?? null);
            setCalculationStatus(data.calculationStatus ?? null);
            setCoverageItems(data.coverageItems ?? []);
            setCoverageWarnings(data.coverageWarnings ?? []);
            setAnalysisFresh(data.analysisFresh);
            setQuoteEmailSent(false);
            setLineItems(items);
            setBody("");
            setPdfUrl(null);
            invalidatePreview();
            setSavedSnapshot(snapshot(fields));
        } catch (err) {
            setError(err instanceof ApiError ? err.message : "Az elemzés sikertelen");
        } finally {
            setBusyAction(null);
        }
    }

    function requestManualDraft() {
        if (draftId) {
            setManualDraftConfirmationOpen(true);
            return;
        }
        void createManualDraft();
    }

    async function createManualDraft() {
        setManualDraftConfirmationOpen(false);
        setBusyAction("manual");
        setError(null);
        setSaveSuccess(null);
        try {
            const data = await apiFetch<GenerateDraftResponse>(`/api/drafts/manual/${emailId}`, {
                method: "POST",
                body: {
                    clientName: clientName || email?.fromAddress || "Érdeklődő",
                    additionalNotes,
                },
            });
            setDraftId(data.draftId);
            setBody("");
            setPdfUrl(null);
            invalidatePreview();
            applySavedDraft(data);
            setAnalysisFresh(data.analysisFresh ?? true);
            setSaveSuccess("Üres kézi ajánlat indult. Add hozzá a tételeket és az árakat.");
        } catch (err) {
            setError(err instanceof ApiError ? err.message : "A kézi ajánlat létrehozása sikertelen.");
        } finally {
            setBusyAction(null);
        }
    }

    function buildPayload(items = lineItems) {
        return {
            clientName: clientName || email?.fromAddress || "Érdeklődő",
            additionalNotes,
            includeAdditionalNotes,
            lineItems: items.map((item) => ({
                ...item,
                quantity: item.quantity == null ? null : Number(item.quantity),
                unitPrice: Number(item.unitPrice || 0),
                subtotal: item.quantity == null
                    ? null
                    : Math.round(Number(item.quantity) * Number(item.unitPrice || 0)),
            })),
            expectedVersion: draftVersion,
        };
    }

    function applySavedDraft(data: GenerateDraftResponse) {
        const fields: DraftFields = {
            clientName: data.clientName ?? "",
            additionalNotes: data.additionalNotes ?? "",
            includeAdditionalNotes: data.includeAdditionalNotes ?? false,
            lineItems: normalizeLineItems(data.lineItems),
        };
        setClientName(fields.clientName);
        setAdditionalNotes(fields.additionalNotes);
        setIncludeAdditionalNotes(fields.includeAdditionalNotes);
        setVatRegistered(data.vatRegistered ?? false);
        setTaxRegime(data.taxRegime ?? "AAM");
        setVatRate(data.vatRate ?? null);
        setVatAmount(data.vatAmount ?? null);
        setGrossTotal(data.grossQuotePrice ?? null);
        setTaxConfigurationValid(data.taxConfigurationValid ?? true);
        setDraftVersion(data.draftVersion ?? null);
        setQuoteSnapshot(data.quoteSnapshot ?? null);
        setNetQuotePrice(data.netQuotePrice ?? null);
        setCalculationStatus(data.calculationStatus ?? null);
        setLineItems(fields.lineItems);
        setCoverageItems(data.coverageItems ?? []);
        setCoverageWarnings(data.coverageWarnings ?? []);
        setAnalysisFresh(data.analysisFresh ?? true);
        setQuoteEmailSent(data.quoteEmailSent ?? false);
        setSavedSnapshot(snapshot(fields));
    }

    async function save(items = lineItems): Promise<GenerateDraftResponse | null> {
        if (!draftId) return null;
        const payload = buildPayload(items);
        setBusyAction("save");
        setError(null);
        setSaveSuccess(null);

        try {
            const data = await apiFetch<GenerateDraftResponse>(`/api/drafts/${draftId}/save`, {
                method: "POST",
                body: payload,
            });
            applySavedDraft(data);
            setSaveSuccess("A módosítások mentésre kerültek.");
            return data;
        } catch (err) {
            setVersionConflict(err instanceof ApiError && err.status === 409);
            setError(err instanceof ApiError ? err.message : "A mentés sikertelen");
            return null;
        } finally {
            setBusyAction(null);
        }
    }

    async function resolveClarification(
        clarificationId: string, action: ClarificationAction, value?: number,
    ) {
        if (!draftId || busyAction !== null) return;
        let expectedVersion = draftVersion;
        if (isDirty) {
            const saved = await save();
            if (!saved) return;
            expectedVersion = saved.draftVersion ?? null;
        }
        if (expectedVersion == null) {
            setError("Az ajánlat verziója nem elérhető. Töltsd be újra az ajánlatot.");
            return;
        }

        setBusyAction("save");
        setError(null);
        setSaveSuccess(null);
        invalidatePreview();
        try {
            const data = await apiFetch<GenerateDraftResponse>(`/api/drafts/${draftId}/clarifications`, {
                method: "POST",
                body: {
                    expectedVersion,
                    answers: [{clarificationId, action, value: value ?? null}],
                },
            });
            applySavedDraft(data);
            setBody("");
            setPdfUrl(null);
            setSaveSuccess("A pontosítás mentésre került, a számítás frissült.");
        } catch (err) {
            setVersionConflict(err instanceof ApiError && err.status === 409);
            setError(err instanceof ApiError ? err.message : "A pontosítás mentése sikertelen.");
        } finally {
            setBusyAction(null);
        }
    }

    async function saveAdditionalNotes(): Promise<boolean> {
        if (draftId) {
            return Boolean(await save());
        }
        if (busyAction !== null) return false;

        setBusyAction("save");
        setError(null);
        setSaveSuccess(null);
        try {
            const result = await apiFetch<{ additionalNotes: string | null }>(`/api/drafts/notes/${emailId}`, {
                method: "POST",
                body: {additionalNotes},
            });
            const fields: DraftFields = {
                clientName,
                additionalNotes: result.additionalNotes ?? "",
                includeAdditionalNotes,
                lineItems,
            };
            setAdditionalNotes(fields.additionalNotes);
            setSavedSnapshot(snapshot(fields));
            setSaveSuccess("A kiegészítés mentésre került.");
            return true;
        } catch (err) {
            setError(err instanceof ApiError ? err.message : "A kiegészítés mentése sikertelen.");
            return false;
        } finally {
            setBusyAction(null);
        }
    }

    useEffect(() => {
        savePendingChangesRef.current = async () => {
            if (!isDirty) return true;
            if (busyAction !== null) return false;
            return draftId ? Boolean(await save()) : saveAdditionalNotes();
        };
    });

    useEffect(() => {
        if (!onRegisterSave) return;
        const savePendingChanges = () => savePendingChangesRef.current();
        onRegisterSave(savePendingChanges);
        return () => onRegisterSave(null);
    }, [onRegisterSave]);

    async function addCatalogLine(
        workId: string, catalogItemId: number, unmappedId: string | null,
        parameters: { id: string; value: number; unit: string }[]
    ) {
        if (!draftId || busyAction !== null) return;
        setBusyAction("save");
        setError(null);
        try {
            const data = await apiFetch<GenerateDraftResponse>(`/api/drafts/${draftId}/work-mappings`, {
                method: "POST",
                body: {
                    workId, catalogItemId, expectedVersion: draftVersion, unmappedId,
                    parameters,
                },
            });
            applySavedDraft(data);
            setSaveSuccess("A katalógustétel hozzáadva, a lefedettséget ellenőrizd újra.");
        } catch (err) {
            setVersionConflict(err instanceof ApiError && err.status === 409);
            setError(err instanceof ApiError ? err.message : "A katalógustétel hozzáadása sikertelen.");
        } finally {
            setBusyAction(null);
        }
    }

    function updateLineItem(index: number, value: string | number) {
        invalidatePreview();
        const currentItem = lineItems[index];
        if (currentItem && String(currentItem.quantity ?? "") !== String(value)) {
            setCoverageItems((current) => current.map((work) =>
                work.status === "INCLUDED" && work.linkedLineItemId === currentItem.lineItemId
                    ? {...work, status: "NEEDS_REVIEW", linkedLineItemId: null, userConfirmed: false}
                    : work));
        }
        setLineItems((current) => {
            const next = [...current];
            const row = {...next[index]};
            const quantity = value === "" ? null : Number(value);
            row.quantity = quantity != null && Number.isFinite(quantity) ? quantity : null;
            row.subtotal = row.quantity == null
                ? null : Math.round(row.quantity * Number(row.unitPrice || 0));
            next[index] = row;
            return next;
        });
    }

    function updateUnitPrice(index: number, value: string) {
        invalidatePreview();
        setLineItems((current) => current.map((item, currentIndex) => currentIndex === index
            ? {
                ...item,
                unitPrice: Number(value) || 0,
                priceOverridden: value !== "" && (Number(value) || 0) !== item.catalogUnitPrice,
                priceOverrideReason: value !== "" && (Number(value) || 0) !== item.catalogUnitPrice
                    ? item.priceOverrideReason ?? "" : null,
                subtotal: item.quantity == null
                    ? null : Math.round(Number(item.quantity) * (Number(value) || 0)),
            }
            : item));
    }

    function updateCalculationParameter(lineIndex: number, parameterIndex: number, value: string) {
        invalidatePreview();
        setLineItems((current) => current.map((item, index) => {
            if (index !== lineIndex) return item;
            const parameters = [...(item.calculationParameters ?? [])];
            const parameter = parameters[parameterIndex];
            if (parameter) parameters[parameterIndex] = {
                ...parameter,
                value: value === "" ? null : Number(value),
                source: parameter.source === "AI_ASSUMPTION" && value !== ""
                    ? "USER_OVERRIDE" : parameter.source,
                approved: parameter.source === "AI_ASSUMPTION" && value !== ""
                    ? true : parameter.approved,
                rejected: false,
            };
            return {
                ...item,
                assumptionsApproved: parameters.some((candidate) => candidate.source === "AI_ASSUMPTION")
                    ? false : item.assumptionsApproved,
                calculationParameters: parameters,
            };
        }));
    }

    function rejectAssumption(lineIndex: number, parameterIndex: number) {
        invalidatePreview();
        setLineItems((current) => current.map((item, index) => {
            if (index !== lineIndex) return item;
            const parameters = [...(item.calculationParameters ?? [])];
            const parameter = parameters[parameterIndex];
            if (parameter?.source === "AI_ASSUMPTION") {
                parameters[parameterIndex] = {
                    ...parameter, value: null, approved: false, rejected: true,
                };
            }
            return {...item, assumptionsApproved: false, calculationParameters: parameters};
        }));
    }

    function updatePriceOverrideReason(index: number, reason: string) {
        setLineItems((current) => current.map((item, currentIndex) => currentIndex === index
            ? {...item, priceOverrideReason: reason}
            : item));
    }

    function approveAssumptions(index: number, approved: boolean) {
        invalidatePreview();
        setLineItems((current) => current.map((item, currentIndex) => currentIndex === index
            ? {
                ...item,
                assumptionsApproved: approved,
                calculationParameters: (item.calculationParameters ?? []).map((parameter) =>
                    parameter.source === "AI_ASSUMPTION"
                        ? {...parameter, approved}
                        : parameter),
            }
            : item));
    }

    async function approveWorkEstimate(workId: string) {
        if (!draftId || busyAction !== null) return;
        const estimateLines = (quoteSnapshot?.lineItems ?? []).filter((line) =>
            line.workId === workId
            && line.chargeable
            && line.calculationResult.status === "ESTIMATE");
        const estimateLineIds = new Set(estimateLines.map((line) => line.lineItemId));
        const lineToInclude = estimateLines[0];
        if (!lineToInclude) return;

        const updatedItems = lineItems.map((item) => {
            if (!item.lineItemId || !estimateLineIds.has(item.lineItemId)) return item;
            return {
                ...item,
                assumptionsApproved: true,
                calculationParameters: (item.calculationParameters ?? []).map((parameter) =>
                    parameter.source === "AI_ASSUMPTION" && parameter.value !== null && !parameter.rejected
                        ? {...parameter, approved: true}
                        : parameter),
            };
        });
        invalidatePreview();
        const saved = await saveCoverageDecision(
            workId, "INCLUDED", lineToInclude.lineItemId, updatedItems);
        if (saved) setSaveSuccess("A becslést jóváhagytad, a munka bekerült az ajánlatba.");
    }

    function approveAllAssumptions() {
        invalidatePreview();
        setLineItems((current) => current.map((item) => {
            const parameters = item.calculationParameters ?? [];
            const estimates = parameters.filter((parameter) =>
                parameter.source === "AI_ASSUMPTION" && !parameter.rejected);
            if (estimates.length === 0 || estimates.some((parameter) => parameter.value === null)) return item;
            const updatedParameters = parameters.map((parameter) =>
                parameter.source === "AI_ASSUMPTION" && parameter.value !== null && !parameter.rejected
                    ? {...parameter, approved: true}
                    : parameter);
            return {
                ...item,
                assumptionsApproved: true,
                calculationParameters: updatedParameters,
            };
        }));
    }

    async function saveCoverageDecision(
        issueId: string,
        status: CoverageStatus,
        lineItemId?: string,
        items = lineItems,
    ): Promise<boolean> {
        if (!draftId || busyAction !== null) return false;
        setBusyAction("save");
        setError(null);
        setSaveSuccess(null);
        setSavedCoverageDecisionId(null);
        invalidatePreview();
        try {
            const data = await apiFetch<GenerateDraftResponse>(`/api/drafts/${draftId}/coverage/${encodeURIComponent(issueId)}`, {
                method: "PUT",
                body: {
                    status,
                    lineItemId: lineItemId ?? null,
                    draft: buildPayload(items),
                },
            });
            applySavedDraft(data);
            setSavedCoverageDecisionId(issueId);
            return true;
        } catch (err) {
            setVersionConflict(err instanceof ApiError && err.status === 409);
            setError(err instanceof ApiError ? err.message : "Az ellenőrzési döntés mentése sikertelen");
            return false;
        } finally {
            setBusyAction(null);
        }
    }

    async function preview(markReviewed: boolean): Promise<boolean> {
        if (!draftId) return false;
        const payload = buildPayload();
        setBusyAction("preview");
        setError(null);
        setSaveSuccess(null);

        try {
            const data = await apiFetch<GenerateDraftResponse>(`/api/drafts/${draftId}/preview`, {
                method: "POST",
                body: payload,
            });
            setBody(data.draftBody ?? "");
            applySavedDraft(data);
            const pdf = await apiFetchBlob(`/api/drafts/${draftId}/pdf`);
            scrollToPdfPreviewOnUpdate.current = markReviewed;
            setPdfUrl(URL.createObjectURL(pdf));
            setPreviewGenerated(true);
            return true;
        } catch (err) {
            setVersionConflict(err instanceof ApiError && err.status === 409);
            setError(err instanceof ApiError ? err.message : "Az előnézet generálása sikertelen");
            return false;
        } finally {
            setBusyAction(null);
        }
    }

    async function finalizeQuoteEmail(
        confirmIncomplete: boolean,
        expectedFingerprint = confirmationFingerprint,
    ) {
        if (!draftId) return;
        const payload = buildPayload();
        setBusyAction("finalize");
        setError(null);
        setSaveSuccess(null);

        try {
            const data = await apiFetch<GenerateDraftResponse>(`/api/drafts/${draftId}/finalize`, {
                method: "POST",
                body: {
                    ...payload,
                    confirmIncomplete,
                    confirmedFingerprint: expectedFingerprint,
                    expectedVersion: draftVersion,
                },
            });
            applySavedDraft(data);
            setConfirmationIssues(null);
            setConfirmationFingerprint(null);
            setSaveSuccess("Az ajánlatot tartalmazó e-mailt elküldtük az ügyfélnek.");
            onSent();
        } catch (err) {
            setVersionConflict(err instanceof ApiError && err.status === 409);
            setError(err instanceof ApiError ? err.message : "Az ajánlat e-mailben történő elküldése sikertelen.");
        } finally {
            setBusyAction(null);
        }
    }

    async function addManualLine(input: {
        name: string; quantity: number; unit: string; netUnitPrice: number;
        itemType: NonNullable<DraftLineItem["itemType"]>; workId?: string;
    }) {
        if (!draftId || draftVersion == null || busyAction !== null) return;
        setBusyAction("save");
        setError(null);
        try {
            const data = await apiFetch<GenerateDraftResponse>(`/api/drafts/${draftId}/manual-lines`, {
                method: "POST",
                body: {...input, expectedVersion: draftVersion},
            });
            applySavedDraft(data);
            setSaveSuccess(input.workId
                ? "Az AI-javaslatot felvetted az ajánlatba."
                : "A kézi ajánlati tétel hozzáadva.");
        } catch (err) {
            setVersionConflict(err instanceof ApiError && err.status === 409);
            setError(err instanceof ApiError ? err.message : "A kézi tétel hozzáadása sikertelen.");
        } finally {
            setBusyAction(null);
        }
    }

    async function updateManualLine(lineItemId: string, input: {
        name: string; quantity: number; unit: string; netUnitPrice: number;
        itemType: NonNullable<DraftLineItem["itemType"]>;
    }) {
        if (!draftId || draftVersion == null || busyAction !== null) return;
        setBusyAction("save");
        setError(null);
        try {
            const data = await apiFetch<GenerateDraftResponse>(
                `/api/drafts/${draftId}/manual-lines/${encodeURIComponent(lineItemId)}`, {
                    method: "PUT",
                    body: {...input, expectedVersion: draftVersion},
                });
            applySavedDraft(data);
            setSaveSuccess("A kézi ajánlati tétel módosításai mentésre kerültek.");
        } catch (err) {
            setVersionConflict(err instanceof ApiError && err.status === 409);
            setError(err instanceof ApiError ? err.message : "A kézi tétel módosítása sikertelen.");
        } finally {
            setBusyAction(null);
        }
    }

    async function deleteLine(lineItemId: string) {
        if (!draftId || draftVersion == null || busyAction !== null) return;
        setBusyAction("save");
        setError(null);
        try {
            const data = await apiFetch<GenerateDraftResponse>(
                `/api/drafts/${draftId}/lines/${encodeURIComponent(lineItemId)}?expectedVersion=${draftVersion}`,
                {method: "DELETE"},
            );
            applySavedDraft(data);
            setSaveSuccess("Az ajánlati tétel törölve.");
        } catch (err) {
            setVersionConflict(err instanceof ApiError && err.status === 409);
            setError(err instanceof ApiError ? err.message : "Az ajánlati tétel törlése sikertelen.");
        } finally {
            setBusyAction(null);
        }
    }

    async function deleteAiRecommendation(workId: string) {
        if (!draftId || draftVersion == null || busyAction !== null) return;
        setBusyAction("save");
        setError(null);
        try {
            const data = await apiFetch<GenerateDraftResponse>(
                `/api/drafts/${draftId}/ai-recommendations/${encodeURIComponent(workId)}?expectedVersion=${draftVersion}`,
                {method: "DELETE"},
            );
            applySavedDraft(data);
            setSaveSuccess("Az AI-javaslatot törölted az ajánlatból.");
        } catch (err) {
            setVersionConflict(err instanceof ApiError && err.status === 409);
            setError(err instanceof ApiError ? err.message : "Az AI-javaslat törlése sikertelen.");
        } finally {
            setBusyAction(null);
        }
    }

    async function reloadDraft() {
        if (!draftId || busyAction !== null) return;
        setBusyAction("save");
        setError(null);
        try {
            applySavedDraft(await apiFetch<GenerateDraftResponse>(`/api/drafts/${draftId}`));
            setVersionConflict(false);
            setSaveSuccess("A legfrissebb mentett ajánlat betöltve.");
        } catch (err) {
            setError(err instanceof ApiError ? err.message : "Az ajánlat újratöltése sikertelen.");
        } finally {
            setBusyAction(null);
        }
    }

    async function sendQuoteEmail() {
        if (!draftId || busyAction !== null) return;
        if (!recipientEmail.trim()) {
            setError("Az ajánlat elküldéséhez add meg az ügyfél e-mail-címét.");
            return;
        }
        if (isDirty) {
            setSendConfirmationOpen(true);
            return;
        }
        await sendQuoteEmailAfterConfirmation();
    }

    async function confirmSendQuoteEmail() {
        setSendConfirmationOpen(false);
        await sendQuoteEmailAfterConfirmation();
    }

    async function sendQuoteEmailAfterConfirmation() {
        if (!draftId || busyAction !== null) return;
        if (!recipientEmail.trim()) {
            setError("Az ajánlat elküldéséhez add meg az ügyfél e-mail-címét.");
            return;
        }
        try {
            await apiFetch(`/api/emails/${emailId}/recipient`, {
                method: "PATCH",
                body: {customerEmail: recipientEmail},
            });
        } catch (err) {
            setError(err instanceof ApiError ? err.message : "Az ügyfél e-mail-címének mentése sikertelen.");
            return;
        }
        const saved = await save();
        if (!saved) return;
        if (!previewGenerated && !(await preview(false))) return;
        setBusyAction("save");
        setError(null);
        let shouldFinalize = false;
        let currentQuoteFingerprint: string | null = null;
        try {
            const coverage = await apiFetch<CoverageResponse>(`/api/drafts/${draftId}/coverage`);
            currentQuoteFingerprint = coverage.quoteFingerprint;
            setCoverageItems(coverage.workItems);
            setCoverageWarnings(coverage.warnings);
            setAnalysisFresh(coverage.analysisFresh);
            setConfirmationFingerprint(coverage.quoteFingerprint);
            if (coverage.unresolvedIssues.length > 0) {
                setConfirmationIssues(coverage.unresolvedIssues);
            } else {
                shouldFinalize = true;
            }
        } catch (err) {
            setError(err instanceof ApiError ? err.message : "Az ajánlat ellenőrzése sikertelen");
        } finally {
            setBusyAction(null);
        }
        if (shouldFinalize) await finalizeQuoteEmail(false, currentQuoteFingerprint);
    }

    if (!isQuoteRequest) {
        return (
            <section className="rounded-2xl border border-amber-200 bg-amber-50 p-5">
                <p className="text-sm font-medium text-amber-900">
                    Az AI-ajánlatkészítés csak ajánlatkérés kategóriájú levelekhez érhető el.
                </p>
            </section>
        );
    }

    return (
        <section className="min-w-0 space-y-4 pb-64 sm:pb-48 xl:pb-32">
            {error && (
                <div role="alert"
                     className="flex items-start gap-3 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-800">
                    <span className="mt-0.5 font-bold" aria-hidden="true">!</span>
                    <p className="min-w-0 break-words">{error}</p>
                </div>
            )}
            {versionConflict && (
                <button type="button" onClick={() => void reloadDraft()} disabled={busyAction !== null}
                        className="rounded-lg border border-amber-300 bg-amber-50 px-3 py-2 text-sm font-semibold text-amber-950 disabled:opacity-50">
                    Legfrissebb ajánlat betöltése
                </button>
            )}

            <label
                className="block rounded-xl border border-slate-200 bg-white p-4 text-sm font-semibold text-slate-800">
                Ajánlat címzettje
                <input type="email" required maxLength={255} value={recipientEmail}
                       onChange={(event) => setRecipientEmail(event.target.value)}
                       onBlur={() => {
                           if (recipientEmail.trim()) {
                               void apiFetch(`/api/emails/${emailId}/recipient`, {
                                   method: "PATCH",
                                   body: {customerEmail: recipientEmail},
                               }).catch((err: unknown) => setError(
                                   err instanceof ApiError ? err.message : "Az e-mail-cím mentése sikertelen.",
                               ));
                           }
                       }}
                       className="mt-2 w-full rounded-lg border border-slate-300 px-3 py-2 font-normal"/>
                <span className="mt-1 block text-xs font-normal text-slate-500">
                    A kiküldés a MIRA központi e-mail-címéről történik.
                </span>
            </label>

            {busyAction && (
                <p role="status" aria-busy={busyAction === "analyze"}
                   className="flex items-center gap-2 rounded-xl border border-brand-100 bg-brand-50 px-4 py-2.5 text-sm font-medium text-brand-800">
                    {busyAction === "analyze" && (
                        <span
                            aria-hidden="true"
                            className="h-4 w-4 shrink-0 animate-spin rounded-full border-2 border-brand-700 border-r-transparent"
                        />
                    )}
                    <span>
                        {busyAction === "analyze" && "Mira elemzi a levelet és összeállítja a javasolt tételeket…"}
                        {busyAction === "manual" && "A kézi ajánlat előkészítése folyamatban…"}
                        {busyAction === "save" && "Az ajánlat módosításainak mentése folyamatban…"}
                        {busyAction === "preview" && "A PDF-előnézet készítése folyamatban…"}
                        {busyAction === "finalize" && "Az ajánlat e-mailben történő elküldése folyamatban…"}
                    </span>
                </p>
            )}

            <DraftAnalysisPanel
                emailId={emailId}
                draftId={draftId}
                clientName={clientName}
                additionalNotes={additionalNotes}
                includeAdditionalNotes={includeAdditionalNotes}
                coverageItems={coverageItemsForReview}
                coverageWarnings={coverageWarnings}
                savedCoverageDecisionId={savedCoverageDecisionId}
                lineItems={lineItems}
                quoteSnapshot={quoteSnapshot}
                catalogItems={catalogItems}
                onAddCatalogLine={addCatalogLine}
                onResolveClarification={(clarificationId, action, value) => {
                    void resolveClarification(clarificationId, action, value);
                }}
                notesDirty={isDirty}
                notesSaving={busyAction === "save"}
                saveSuccess={saveSuccess}
                analysisFresh={analysisFresh}
                quoteSetupStatus={quoteSetupStatus}
                quoteSetupError={quoteSetupError}
                busy={busyAction !== null}
                onAnalyze={analyze}
                onCreateManualDraft={requestManualDraft}
                onSaveAdditionalNotes={saveAdditionalNotes}
                onClientNameChange={(value) => {
                    invalidatePreview();
                    setClientName(value);
                }}
                onAdditionalNotesChange={(value) => {
                    invalidatePreview();
                    if (value !== additionalNotes) setAnalysisFresh(false);
                    setSaveSuccess(null);
                    setAdditionalNotes(value);
                }}
                onIncludeAdditionalNotesChange={(value) => {
                    invalidatePreview();
                    setIncludeAdditionalNotes(value);
                }}
                onSetWorkDecision={(workId, status, lineItemId) => {
                    void saveCoverageDecision(workId, status, lineItemId);
                }}
                onApproveEstimate={(workId) => {
                    void approveWorkEstimate(workId);
                }}
                onAcknowledgeWarning={(warningId, acknowledged) => {
                    void saveCoverageDecision(
                        warningId,
                        acknowledged ? "INCLUDED" : "NEEDS_REVIEW",
                    );
                }}
            />

            {draftId && (
                <>
                    <QuoteLineItemsEditor
                        lineItems={lineItems}
                        quoteSnapshot={quoteSnapshot}
                        busy={busyAction !== null}
                        onUpdateQuantity={updateLineItem}
                        onUpdateUnitPrice={updateUnitPrice}
                        onUpdatePriceReason={updatePriceOverrideReason}
                        onUpdateParameter={updateCalculationParameter}
                        onApproveAssumptions={approveAssumptions}
                        onApproveAllAssumptions={approveAllAssumptions}
                        onRejectAssumption={rejectAssumption}
                        onAddManualLine={addManualLine}
                        onDeleteAiRecommendation={deleteAiRecommendation}
                        onUpdateManualLine={updateManualLine}
                        onDeleteLine={deleteLine}
                    />
                    <DraftActions
                        draftId={draftId}
                        lineItemCount={lineItems.length}
                        hasOpenClarifications={hasOpenClarifications}
                        hasPendingAiRecommendations={hasPendingAiRecommendations}
                        hasUnapprovedEstimate={hasUnapprovedEstimate}
                        busyAction={busyAction}
                        isDirty={isDirty}
                        quoteEmailSent={quoteEmailSent}
                        saveSuccess={saveSuccess}
                        total={total}
                        calculationStatus={calculationStatus}
                        taxRegime={taxRegime ?? "AAM"}
                        vatRate={vatRate}
                        vatAmount={displayedVatAmount}
                        grossTotal={displayedGrossTotal}
                        taxConfigurationValid={taxConfigurationValid}
                        onSave={save}
                        onPreview={() => preview(true)}
                        onSendQuoteEmail={sendQuoteEmail}
                    />
                </>
            )}

            {analysisConfirmationOpen && (
                <ConfirmationDialog
                    title="Új AI-elemzés indítása?"
                    description="Az új AI-elemzés frissíti a felismert munkákat. A változatlan munkákhoz tartozó, továbbra is érvényes lefedettségi döntések megmaradhatnak. A megváltozott ajánlati sorokat újra ellenőrizni kell."
                    confirmLabel="Folytatás az új elemzéssel"
                    onCancel={() => setAnalysisConfirmationOpen(false)}
                    onConfirm={() => void runAnalysis()}
                />
            )}

            {manualDraftConfirmationOpen && (
                <ConfirmationDialog
                    title="Új kézi ajánlat indítása?"
                    description="Egy üres, AI-javaslatoktól független ajánlat indul. A jelenlegi mentett ajánlat megmarad, de a nem mentett módosítások nem kerülnek át."
                    confirmLabel="Kézi ajánlat indítása"
                    onCancel={() => setManualDraftConfirmationOpen(false)}
                    onConfirm={() => void createManualDraft()}
                />
            )}

            {sendConfirmationOpen && (
                <ConfirmationDialog
                    title="Módosított ajánlat folytatása?"
                    description="Az aktuális ajánlat módosításait mentjük, mielőtt folytatod az e-mail küldését. Folytatod?"
                    confirmLabel="Mentés és folytatás"
                    onCancel={() => setSendConfirmationOpen(false)}
                    onConfirm={() => void confirmSendQuoteEmail()}
                />
            )}

            {confirmationIssues && (
                <ConfirmationDialog
                    title="Az ajánlat ellenőrzést igényel"
                    description="Az alábbi munkák vagy AI-figyelmeztetések még nincsenek feloldva. Az ajánlat e-mailben így is elküldhető."
                    cancelLabel="Vissza az ajánlathoz"
                    confirmLabel="Ajánlat elküldése így is"
                    busyLabel="E-mail küldése…"
                    busy={busyAction === "finalize"}
                    onCancel={() => {
                        setConfirmationIssues(null);
                        setConfirmationFingerprint(null);
                        document.getElementById("quote-coverage")?.scrollIntoView({
                            behavior: "smooth",
                            block: "center",
                        });
                    }}
                    onConfirm={() => void finalizeQuoteEmail(true)}
                >
                    <ul className="mt-4 max-h-64 space-y-2 overflow-y-auto rounded-xl border border-amber-100 bg-amber-50/60 p-3 text-sm text-slate-800">
                        {confirmationIssues.map((issue, index) => (
                            <li key={`${issue}-${index}`} className="break-words rounded-lg bg-white px-3 py-2">
                                {issue}
                            </li>
                        ))}
                    </ul>
                </ConfirmationDialog>
            )}

        </section>
    );
}
