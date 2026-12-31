package com.buildassist.service;

import com.buildassist.model.TradeProfile;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class HungarianConstructionVocabulary {

    private static final int MAX_PROMPT_TOKENS = 180;
    private static final Pattern UNSUPPORTED_CHARACTERS = Pattern.compile("[^\\p{L}\\p{N} .,/+-]");
    private static final List<String> COMMON_TERMS = List.of(
            "építőipari munkák", "felület-előkészítés", "bontás", "javítás", "anyag",
            "munkadíj", "mennyiség", "négyzetméter", "folyóméter", "köbméter",
            "darab", "centiméter", "méter", "glettelés", "alapozás");
    private static final Map<TradeProfile, List<String>> TRADE_TERMS = Map.of(
            TradeProfile.PAVING, List.of(
                    "térkövezés", "térkő", "szegélykő", "földmunka", "tükörkiemelés",
                    "murva", "zúzottkő", "tömörítés", "ágyazóhomok", "vízelvezetés"),
            TradeProfile.ELECTRICAL, List.of(
                    "villanyszerelés", "vezeték", "kábel", "védőcső", "konnektor",
                    "dugalj", "kapcsoló", "kismegszakító", "elosztótábla", "lámpatest"),
            TradeProfile.PAINTING, List.of(
                    "tisztasági festés", "diszperziós festék", "mélyalapozó", "glettelés",
                    "csiszolás", "élvédő", "mennyezet", "falfelület", "rétegszám"),
            TradeProfile.PLUMBING, List.of(
                    "vízszerelés", "szennyvízcső", "lefolyó", "vízvezeték", "csaptelep",
                    "sarokszelep", "szifon", "radiátor", "bojler", "csőtörés"),
            TradeProfile.MASONRY, List.of(
                    "falazás", "téglafal", "zsalukő", "betonozás", "vasalás",
                    "vakolás", "aljzatbeton", "koszorú", "válaszfal", "alapozás"),
            TradeProfile.TILING, List.of(
                    "burkolás", "hidegburkolat", "járólap", "csempe", "lapméret",
                    "fugázás", "ragasztó", "vízszigetelés", "élvédő", "padlóburkolat"),
            TradeProfile.GENERAL, List.of(
                    "felújítás", "helyszíni felmérés", "aljzatkiegyenlítés",
                    "hőszigetelés", "szigetelés", "állványozás"));

    public String buildPrompt(TradeProfile tradeProfile, List<String> catalogItemNames) {
        Set<String> terms = new LinkedHashSet<>(COMMON_TERMS);
        terms.addAll(TRADE_TERMS.getOrDefault(tradeProfile, TRADE_TERMS.get(TradeProfile.GENERAL)));
        if (catalogItemNames != null) {
            catalogItemNames.stream()
                    .map(this::sanitizeCatalogName)
                    .filter(name -> !name.isBlank())
                    .forEach(terms::add);
        }

        String prefix = "Építőipari szakkifejezések magyar átírásához: ";
        List<String> includedTerms = new ArrayList<>();
        String prompt = prefix;
        for (String term : terms) {
            String candidate = includedTerms.isEmpty()
                    ? prompt + term
                    : prompt + ", " + term;
            if (OpenAiTokenCounter.count(candidate) > MAX_PROMPT_TOKENS) {
                continue;
            }
            includedTerms.add(term);
            prompt = candidate;
        }
        return prompt;
    }

    private String sanitizeCatalogName(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String sanitized = UNSUPPORTED_CHARACTERS.matcher(value.trim()).replaceAll(" ")
                .replaceAll("\\s+", " ");
        if (sanitized.length() > 80) {
            sanitized = sanitized.substring(0, 80).trim();
        }
        return sanitized.toLowerCase(Locale.forLanguageTag("hu-HU"));
    }
}
