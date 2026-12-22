package com.buildassist.service;

import java.util.Locale;
import java.util.Map;

public final class CalculationParameterLabels {

    private static final Map<String, String> DISPLAY_LABELS = Map.ofEntries(
            Map.entry("area", "Terület"),
            Map.entry("surface", "Felület"),
            Map.entry("surfacearea", "Felület"),
            Map.entry("floorarea", "Alapterület"),
            Map.entry("wallarea", "Falfelület"),
            Map.entry("wallareaest", "Falfelület"),
            Map.entry("ceilingarea", "Mennyezet területe"),
            Map.entry("ceilingareaest", "Mennyezet területe"),
            Map.entry("openingarea", "Nyílászárók összterülete"),
            Map.entry("thickness", "Rétegvastagság"),
            Map.entry("layerthickness", "Rétegvastagság"),
            Map.entry("allowance", "Ráhagyás"),
            Map.entry("materialallowance", "Anyagráhagyás"),
            Map.entry("miraallowancepercent", "Anyagráhagyás"),
            Map.entry("wastepercent", "Anyagveszteség"),
            Map.entry("coats", "Rétegszám"),
            Map.entry("layers", "Rétegszám"),
            Map.entry("coverage", "Fedőképesség"),
            Map.entry("coveragerate", "Fedőképesség"),
            Map.entry("length", "Hosszúság"),
            Map.entry("cablelength", "Kábelhossz"),
            Map.entry("width", "Szélesség"),
            Map.entry("height", "Magasság"),
            Map.entry("count", "Darabszám"),
            Map.entry("quantity", "Mennyiség"),
            Map.entry("mappingquantity", "Mennyiség"),
            Map.entry("volume", "Térfogat"),
            Map.entry("perimeter", "Kerület"),
            Map.entry("doorcount", "Ajtók darabszáma"),
            Map.entry("windowcount", "Ablakok darabszáma"));

    private static final Map<String, String> CLARIFICATION_PHRASES = Map.ofEntries(
            Map.entry("area", "a területet"),
            Map.entry("surface", "a felületet"),
            Map.entry("surfacearea", "a felületet"),
            Map.entry("floorarea", "az alapterületet"),
            Map.entry("wallarea", "a falak felületét"),
            Map.entry("ceilingarea", "a mennyezet területét"),
            Map.entry("openingarea", "a nyílászárók összterületét"),
            Map.entry("thickness", "a rétegvastagságot"),
            Map.entry("layerthickness", "a rétegvastagságot"),
            Map.entry("allowance", "a ráhagyás mértékét"),
            Map.entry("materialallowance", "az anyagráhagyás mértékét"),
            Map.entry("miraallowancepercent", "az anyagráhagyás mértékét"),
            Map.entry("wastepercent", "az anyagveszteség mértékét"),
            Map.entry("coats", "a rétegek számát"),
            Map.entry("layers", "a rétegek számát"),
            Map.entry("coverage", "a fedőképességet"),
            Map.entry("coveragerate", "a fedőképességet"),
            Map.entry("length", "a hosszt"),
            Map.entry("cablelength", "a kábel hosszát"),
            Map.entry("width", "a szélességet"),
            Map.entry("height", "a magasságot"),
            Map.entry("count", "a darabszámot"),
            Map.entry("quantity", "a mennyiséget"),
            Map.entry("mappingquantity", "a mennyiséget"),
            Map.entry("volume", "a térfogatot"),
            Map.entry("perimeter", "a kerületet"),
            Map.entry("doorcount", "az ajtók darabszámát"),
            Map.entry("windowcount", "az ablakok darabszámát"));

    private CalculationParameterLabels() {
    }

    public static String displayLabel(String id) {
        return DISPLAY_LABELS.getOrDefault(normalize(id), "Kiegészítő méret vagy mennyiség");
    }

    public static String clarificationQuestion(String id, String unit) {
        String phrase = CLARIFICATION_PHRASES.getOrDefault(
                normalize(id), "a szükséges méretet vagy mennyiséget");
        return "Kérlek add meg " + phrase + " (" + displayUnit(unit) + ").";
    }

    public static String incompatibleUnitMessage(String id, String inputUnit, String configuredUnit) {
        return "A(z) " + displayLabel(id) + " bemeneti mértékegysége ("
                + displayUnit(inputUnit) + ") nem kompatibilis a katalógustételben beállított ("
                + displayUnit(configuredUnit) + ") mértékegységgel. Ellenőrizd a katalógustétel beállítását.";
    }

    private static String normalize(String id) {
        return id == null ? "" : id.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
    }

    private static String displayUnit(String unit) {
        if (unit == null || unit.isBlank()) {
            return "a megfelelő mértékegységben";
        }
        return switch (unit.trim().toLowerCase(Locale.ROOT)) {
            case "m2" -> "m²";
            case "m3" -> "m³";
            case "m2/l" -> "m²/l";
            case "percent", "százalék", "szazalek" -> "%";
            case "darab" -> "db";
            default -> unit.trim();
        };
    }
}
