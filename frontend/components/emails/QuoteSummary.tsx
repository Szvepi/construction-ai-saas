type Props = {
    netTotal: number | null;
    taxRegime: "AAM" | "VAT_REGISTERED" | "REVERSE_CHARGE_UNSUPPORTED";
    vatRate: number | null;
    vatAmount: number | null;
    grossTotal: number | null;
    taxConfigurationValid: boolean;
    estimate: boolean;
};

function formatCurrency(value: number | null): string {
    if (value == null) return "—";
    return `${new Intl.NumberFormat("hu-HU", {maximumFractionDigits: 0}).format(value)} Ft`;
}

export function QuoteSummary({
                                 netTotal,
                                 taxRegime,
                                 vatRate,
                                 vatAmount,
                                 grossTotal,
                                 taxConfigurationValid,
                                 estimate
                             }: Props) {
    const invalidVatRate = vatRate == null
        || !Number.isFinite(vatRate)
        || vatRate <= 0
        || vatRate > 100;

    return (
        <section
            aria-label="Ajánlat összesítése"
            className="flex min-w-0 flex-wrap items-center gap-x-3 gap-y-1 rounded-xl border border-slate-200 bg-slate-50 px-3 py-2"
        >
            <h2 className="sr-only">Ajánlat összesítése</h2>
            {taxRegime !== "REVERSE_CHARGE_UNSUPPORTED" && (
                <p className="text-sm font-bold tracking-tight text-slate-900">
                    {taxRegime === "AAM" ? "Fizetendő" : "Bruttó"}: {formatCurrency(grossTotal)}
                </p>
            )}
            <p className="text-xs text-slate-600">Nettó: {formatCurrency(netTotal)}</p>
            {taxRegime === "VAT_REGISTERED" && (
                <p className="text-xs text-slate-600">
                    ÁFA{vatRate == null ? "" : ` (${vatRate}%)`}: {formatCurrency(vatAmount)}
                </p>
            )}
            {taxRegime === "AAM" && (
                <p className="text-xs text-slate-600">AAM</p>
            )}
            {estimate && (
                <p className="rounded-full bg-amber-100 px-2 py-0.5 text-[11px] font-semibold text-amber-900">
                    Becslés
                </p>
            )}
            {taxRegime === "REVERSE_CHARGE_UNSUPPORTED" && (
                <p className="text-xs font-medium text-rose-800">Nem támogatott adózási mód.</p>
            )}
            {!taxConfigurationValid && taxRegime === "VAT_REGISTERED" && invalidVatRate && (
                <p className="text-xs text-amber-800">Állíts be érvényes ÁFA-kulcsot a céges adatoknál.</p>
            )}
        </section>
    );
}
