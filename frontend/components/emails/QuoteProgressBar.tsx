export type QuoteProgressData = {
    analysisComplete: boolean;
    analysisFresh: boolean;
    unresolvedWorkCount: number;
    unacknowledgedWarningCount: number;
    openClarificationCount: number;
    lineItemCount: number;
    quoteReady: boolean;
    previewReady: boolean;
    quoteEmailSent: boolean;
};

type Props = {
    progress: QuoteProgressData;
};

type Step = {
    id: "analysis" | "work" | "quote" | "preview" | "send";
    label: string;
    targetId: string;
    done: boolean;
    optional?: boolean;
};

export function QuoteProgressBar({progress}: Props) {
    const workReviewComplete = progress.analysisComplete
        && progress.analysisFresh
        && progress.unresolvedWorkCount === 0
        && progress.openClarificationCount === 0
        && progress.unacknowledgedWarningCount === 0;
    const currentStep = !progress.analysisComplete
        ? "analysis"
        : !workReviewComplete
            ? "work"
            : !progress.quoteReady
                ? "quote"
                : !progress.quoteEmailSent
                    ? "send"
                    : null;
    const steps: Step[] = [
        {
            id: "analysis",
            label: "E-mail elemzése",
            targetId: "draft-analysis",
            done: progress.analysisComplete,
        },
        {
            id: "work",
            label: "Kért munkák",
            targetId: "quote-coverage",
            done: workReviewComplete,
        },
        {
            id: "quote",
            label: "Ajánlat ellenőrzése",
            targetId: "quote-lines",
            done: progress.quoteReady,
        },
        {
            id: "preview",
            label: "PDF-előnézet",
            targetId: progress.previewReady ? "pdf-preview" : "pdf-preview-button",
            done: progress.previewReady,
            optional: true,
        },
        {
            id: "send",
            label: "Ajánlat elküldése",
            targetId: "quote-email-send-button",
            done: progress.quoteEmailSent,
        },
    ];
    const requiredDoneCount = [
        progress.analysisComplete,
        workReviewComplete,
        progress.quoteReady,
        progress.quoteEmailSent,
    ].filter(Boolean).length;
    const progressPercent = Math.round(requiredDoneCount / 4 * 100);

    const currentMessage = currentStep === "analysis"
        ? "Indítsd el az e-mail AI-elemzését."
        : currentStep === "work"
            ? !progress.analysisFresh
                ? "A kiegészítő szöveg változott. Indíts új elemzést."
                : progress.openClarificationCount > 0
                    ? `${progress.openClarificationCount} pontosító kérdés vár válaszra.`
                    : progress.unresolvedWorkCount > 0
                        ? `${progress.unresolvedWorkCount} felismert munka vár ellenőrzésre.`
                        : `${progress.unacknowledgedWarningCount} figyelmeztetés vár ellenőrzésre.`
            : currentStep === "quote"
                ? progress.lineItemCount === 0
                    ? "Adj hozzá legalább egy ajánlati sort."
                    : "Ellenőrizd a mennyiségeket, a számításokat és az adóbeállítást."
                : currentStep === "send"
                    ? "Az ajánlat elkészült. E-mailben elküldheted az ügyfélnek."
                    : "Az ajánlatot tartalmazó e-mail elküldve.";

    function scrollToStep(targetId: string) {
        const target = document.getElementById(targetId)
            ?? document.getElementById("draft-analysis");
        target?.scrollIntoView({behavior: "smooth", block: "start"});
    }

    return (
        <section
            aria-label="Ajánlatkészítés előrehaladása"
            className="mb-5 overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm"
        >
            <div className="flex flex-wrap items-center justify-between gap-3 px-4 pt-4 sm:px-5 sm:pt-5">
                <div>
                    <h2 className="text-sm font-semibold text-slate-900">Ajánlatkészítés</h2>
                    <p className="mt-0.5 text-xs text-slate-500">A PDF-előnézet opcionális</p>
                </div>
                <span className="rounded-full bg-brand-50 px-3 py-1 text-xs font-semibold text-brand-700">
                    {requiredDoneCount}/4 kötelező lépés
                </span>
            </div>
            <div
                className="mx-4 mt-4 h-2 overflow-hidden rounded-full bg-slate-100 sm:mx-5"
                role="progressbar"
                aria-label="Kötelező lépések előrehaladása"
                aria-valuemin={0}
                aria-valuemax={100}
                aria-valuenow={progressPercent}
                aria-valuetext={`${requiredDoneCount} a 4 kötelező lépésből kész`}
            >
                <div
                    className="h-full rounded-full bg-gradient-to-r from-brand-500 to-brand-700 transition-[width] duration-500"
                    style={{width: `${progressPercent}%`}}
                />
            </div>
            <ol className="grid grid-cols-2 gap-2 p-4 sm:grid-cols-5 sm:gap-3 sm:p-5">
                {steps.map((step, index) => {
                    const isCurrent = step.id === currentStep;
                    const stepState = step.done ? "Kész" : step.optional ? "Opcionális" : isCurrent ? "Te következel" : "Hátravan";
                    const cardClass = step.done
                        ? "border-emerald-200 bg-emerald-50/70 hover:border-emerald-300"
                        : isCurrent
                            ? "border-brand-300 bg-brand-50 shadow-sm ring-1 ring-brand-100"
                            : "border-slate-200 bg-white hover:border-slate-300 hover:bg-slate-50";
                    const numberClass = step.done
                        ? "bg-emerald-500 text-white"
                        : isCurrent
                            ? "bg-brand-600 text-white shadow-sm"
                            : "bg-slate-100 text-slate-500";
                    const stateClass = step.done
                        ? "text-emerald-700"
                        : isCurrent
                            ? "text-brand-700"
                            : "text-slate-500";

                    return (
                        <li key={step.id} className="min-w-0">
                            <button
                                type="button"
                                aria-label={`${index + 1}. lépés: ${step.label}. ${stepState}${step.optional ? ", opcionális" : ""}.`}
                                aria-current={isCurrent ? "step" : undefined}
                                onClick={() => scrollToStep(step.targetId)}
                                className={`flex h-full w-full min-w-0 items-start gap-2.5 rounded-xl border p-3 text-left transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-500 focus-visible:ring-offset-2 ${cardClass}`}
                            >
                                <span className={`flex h-7 w-7 shrink-0 items-center justify-center rounded-full text-xs font-bold ${numberClass}`}>
                                    {step.done ? "✓" : index + 1}
                                </span>
                                <span className="min-w-0">
                                    <span className="block text-xs font-semibold leading-5 text-slate-800">{step.label}</span>
                                    <span className={`mt-0.5 block text-[11px] leading-4 ${stateClass}`}>
                                        {step.id === "work" && isCurrent && progress.openClarificationCount > 0
                                            ? `${progress.openClarificationCount} pontosítás vár válaszra`
                                            : step.id === "work" && isCurrent && progress.unresolvedWorkCount > 0
                                                ? `${progress.unresolvedWorkCount} ellenőrizendő`
                                                : step.id === "work" && isCurrent && progress.unacknowledgedWarningCount > 0
                                                    ? `${progress.unacknowledgedWarningCount} figyelmeztetés`
                                                    : stepState}
                                    </span>
                                </span>
                            </button>
                        </li>
                    );
                })}
            </ol>
            <p role="status" className="mx-4 mb-4 rounded-lg bg-slate-50 px-3 py-2.5 text-sm text-slate-600 sm:mx-5 sm:mb-5">
                {currentMessage}
            </p>
        </section>
    );
}
