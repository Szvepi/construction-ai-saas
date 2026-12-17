export function parameterLabel(id: string): string {
    const labels: Record<string, string> = {
        thickness: "Rétegvastagság",
        layerThickness: "Rétegvastagság",
        height: "Belmagasság",
        length: "Hosszúság",
        width: "Szélesség",
        coats: "Rétegek száma",
        layers: "Rétegek száma",
        count: "Darabszám",
        area: "Terület",
    };
    return labels[id] ?? "Kiegészítő méret vagy mennyiség";
}
