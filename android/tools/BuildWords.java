import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.Normalizer;
import java.util.*;
import java.util.function.*;
import java.util.zip.*;

/**
 * Builds app/src/main/assets/lemmas-<code>.bin (en, pt, el, nl, pl, ar, ko, vi, zh, ja) from a Yomitan dictionary made
 * from Wiktionary by wiktionary-to-yomitan (CC BY-SA 4.0):
 * https://huggingface.co/datasets/daxida/wty-release, latest/dict/<code>/en/wty-<code>-en.zip
 *
 * Usage: java tools/BuildWords.java <code> <wty-code-en.zip> <out.bin>
 *
 * Output format, as BuildLemmas.java writes it and Lemmatizer.kt reads it: gzip of UTF-8 lines sorted by form,
 *   form TAB lemma1 [| lemma2 ...]
 * with two differences. A form that is a headword itself has itself among its lemmas, likeliest first (Portuguese "era":
 * ser, era; "casa": casa, casar); nothing after the TAB stands for the form itself alone. And for the languages whose
 * words the app has to find in running text (ar, ko, vi, zh, ja: WORD_LISTS) every headword has a line.
 */
public class BuildWords {
    static final Set<String> WORD_LISTS = Set.of("ar", "ko", "vi", "zh", "ja");
    static final Set<String> SKIP_POS = Set.of("suf", "pref", "phrase", "prov", "prep-phrase", "char", "abbv", "punct", "symbol", "infix", "circumfix", "r");
    static final String INFLECTION = ".*(singular|plural|dual|participle|infinitive|imperative|gerund|genitive|accusative|dative|nominative"
        + "|vocative|locative|instrumental|indicative|subjunctive|conditional|person|comparative|superlative|past|present|jussive"
        + "|construct|definite|partitive|predicative).*";
    static final Set<String> VARIANT = Set.of("alternative", "alt-of", "alternative Brazil", "alternative Portugal", "alternative misspelling",
        "alternative kanji", "alternative kanji kyūjitai", "Simplified-Chinese", "alternative Simplified-Chinese");
    /** Parts of speech whose forms are words of their own: articles, pronouns and the like. */
    static final Set<String> CLOSED = Set.of("artic", "pron", "det", "prep", "conj", "ptcl", "contr", "num");

    /** Very common words the weights get wrong, as "lemma: forms" groups; the lemma goes first. */
    static final Map<String, Map<String, String>> FIRST = Map.of(
        "en", first("be: was were is are am been being; have: has had having; do: does did done doing; go: goes went gone going; get: got getting gotten; say: said"
            + "; see: saw seen; leave: left; find: found; think: thought; make: made; take: took taken; come: came; give: gave given; tell: told"
            + "; know: knew known; keep: kept; hold: held; lose: lost; hear: heard; meet: met; run: ran running; speak: spoke spoken; stand: stood; sit: sat"
            + "; fall: fell fallen; feel: felt; bring: brought; buy: bought; catch: caught; teach: taught; send: sent; spend: spent; build: built; mean: meant"
            + "; pay: paid; write: wrote written; break: broke broken; choose: chose chosen; drive: drove driven; eat: ate eaten; sleep: slept; win: won"
            + "; shoot: shot; lead: led; begin: began begun; become: became; grow: grew grown; throw: threw thrown; wear: wore worn; can: could; will: would"
            + "; shall: should; may: might; man: men; woman: women; child: children; person: people; their: their; an: an; us: us; as: as; I: i"),
        "pt", first("parte: parte; mas: mas; seu: sua suas; num: num; na: na; no: no; nas: nas; nos: nos; dele: dele; da: da; do: do; das: das; dos: dos; às: às; aos: aos; ser: foi era é"),
        "el", first("ο: ο η το του της τον την τη τους τις τα οι των; είμαι: είναι ήταν είσαι; ένας: μια μία ένα έναν; αυτός: αυτό αυτή; πολύς: πολλά; παιδί: παιδιά; χρόνος: χρόνια"),
        "nl", first("zij: zij; we: we; na: na; zijn: is was waren bent ben geweest; hebben: had; je: je; een: een"),
        "pl", first("ja: mnie mną; być: jest jestem są; bardzo: bardziej; dobrze: lepiej; ten: tym tego temu tej tych tę; co: czego czemu czym; wiedzieć: wiesz; móc: może; raz: razy; razem: razem"
            + "; prosić: proszę; dziękować: dziękuję; pan: panie; oko: oczy oczu; ok: ok; człowiek: ludzie ludzi"),
        "ar", first("كل: كل; أنا: أنا; أنت: أنت; نحن: نحن; هنا: هنا; لكن: لكن; كتاب: كتاب; قال: قال قلت قالت; شيء: شيء شيئا; أب: أبي; أم: أمي"
            + "; أن: أنه أنها أني أننا أنهم أنك; إن: إنه إنها إني إننا إنهم إنك انه; ذلك: تلك; من: منه منها مني منك; ب: به بها بك بي بنا; ل: لي لك له لها لنا"
            + "; لدى: لدي; جدا: جدا; تعال: تعال; بدون: بدون; أمكن: يمكن يمكننا; كبير: كبيرة; صغير: صغيرة; علي: علي; على: عليه عليها عليك علينا"));

    private static Map<String, String> first(String groups) {
        Map<String, String> out = new HashMap<>();
        for (String g : groups.split("; ")) for (String form : g.split(": ")[1].split(" ")) out.put(form, g.split(": ")[0]);
        return out;
    }

    static final Set<String> KOREAN_SKIP = Set.of("hangeul", "hanja", "eumhun", "revised", "Yale", "McCune-Reischauer", "North-Korea", "nonstandard");

    static boolean keep(String code, String tag) {
        if (tag.startsWith("alternative Middle") || tag.contains("Second-Round")) return false;
        return switch (code) {
            case "zh" -> tag.equals("Simplified-Chinese");
            case "ja" -> tag.startsWith("alternative kanji");
            case "vi" -> tag.equals("alternative") || tag.equals("alt-of");
            // Every ending of the Korean verb tables counts; what is left out are readings and Chinese characters.
            case "ko" -> !KOREAN_SKIP.contains(tag) && !tag.startsWith("hanja") && !tag.startsWith("dialectal") && !tag.contains("Gyeongsang");
            case "nl" -> !tag.contains("pronoun") && (tag.contains("diminutive") || tag.matches(INFLECTION) || VARIANT.contains(tag));
            default -> tag.matches(INFLECTION) || VARIANT.contains(tag);
        };
    }

    /** One word as the app will ask for it: composed, Arabic without vowel marks; null when the app never asks for it. */
    static String word(String code, String raw) {
        String w = Normalizer.normalize(raw, Normalizer.Form.NFC).trim();
        if (code.equals("ar")) w = w.replaceAll("[\\u0610-\\u061A\\u0640\\u064B-\\u065F\\u0670\\u06D6-\\u06ED]", "");
        int slash = w.indexOf(" /"); // Chinese "traditional /simplified"
        if (code.equals("zh") && slash > 0) w = w.substring(0, slash);
        if (w.isEmpty() || w.indexOf('\t') >= 0 || w.indexOf('|') >= 0) return null;
        if (code.equals("vi") ? w.split(" ").length > 4 : w.chars().anyMatch(Character::isWhitespace)) return null;
        if (w.startsWith("-") || w.endsWith("-") || !Character.isLetter(w.codePointAt(0))) return null;
        Character.UnicodeScript s = Character.UnicodeScript.of(w.codePointAt(0));
        boolean ok = switch (code) {
            case "ar" -> s == Character.UnicodeScript.ARABIC;
            case "ko" -> s == Character.UnicodeScript.HANGUL && w.codePointAt(0) >= 0xAC00;
            case "zh" -> s == Character.UnicodeScript.HAN;
            case "ja" -> s == Character.UnicodeScript.HAN || s == Character.UnicodeScript.HIRAGANA || s == Character.UnicodeScript.KATAKANA;
            case "el" -> s == Character.UnicodeScript.GREEK;
            default -> s == Character.UnicodeScript.LATIN;
        };
        if (!ok) return null;
        // No text runs longer than the app's longest match (12 characters).
        if ((code.equals("zh") || code.equals("ja")) && w.length() > 12) return null;
        return w;
    }

    public static void main(String[] args) throws Exception {
        String code = args[0];
        Map<String, Integer> weight = new HashMap<>(); // headword -> how much its entries say: the more, the commoner the word
        Map<String, LinkedHashSet<String>> forms = new HashMap<>();
        Map<String, LinkedHashSet<String>> spelled = new HashMap<>(); // lowercase headword -> as written
        Map<String, Set<String>> posOf = new HashMap<>();
        try (ZipFile zip = new ZipFile(args[1])) {
            for (ZipEntry e : Collections.list(zip.entries())) {
                if (!e.getName().startsWith("term_bank")) continue;
                String text = new String(zip.getInputStream(e).readAllBytes(), StandardCharsets.UTF_8);
                for (Object o : (List<?>) new Json(text).value()) {
                    List<?> row = (List<?>) o;
                    String term = word(code, (String) row.get(0));
                    if (term == null) continue;
                    List<?> glossary = (List<?>) row.get(5);
                    if (glossary.isEmpty()) continue;
                    if (glossary.get(0) instanceof List<?>) {
                        for (Object g : glossary) {
                            List<?> d = (List<?>) g;
                            String lemma = word(code, (String) d.get(0));
                            if (lemma == null || ((List<?>) d.get(1)).stream().noneMatch(t -> keep(code, (String) t))) continue;
                            // The article is no part of the word: the app takes it off itself.
                            if (code.equals("ar") && term.startsWith("ال") && !lemma.startsWith("ال") && term.length() > 4) continue;
                            if (!lemma.equals(term)) forms.computeIfAbsent(term.toLowerCase(Locale.ROOT), k -> new LinkedHashSet<>()).add(lemma);
                        }
                    } else {
                        String pos = ((String) row.get(2)).split(" ")[0];
                        boolean hanChar = pos.equals("char") && (code.equals("zh") || code.equals("ja"));
                        if (SKIP_POS.contains(pos) && !hanChar) continue;
                        weight.merge(term, Json.length(glossary), Integer::sum);
                        posOf.computeIfAbsent(term, k -> new HashSet<>()).add(pos);
                        spelled.computeIfAbsent(term.toLowerCase(Locale.ROOT), k -> new LinkedHashSet<>()).add(term);
                    }
                }
            }
        }
        if (code.equals("zh")) simplifiedCharacters(forms);
        boolean list = WORD_LISTS.contains(code);
        Map<String, List<String>> out = new HashMap<>();
        Set<String> keys = new HashSet<>(forms.keySet());
        if (list) keys.addAll(spelled.keySet());
        keys.addAll(FIRST.getOrDefault(code, Map.of()).keySet());
        for (String f : keys) {
            List<String> self = new ArrayList<>(spelled.getOrDefault(f, new LinkedHashSet<>()));
            self.sort(Comparator.comparingInt((String s) -> s.equals(f) ? 0 : 1)); // the lowercase word before the name
            List<String> rest = new ArrayList<>(forms.getOrDefault(f, new LinkedHashSet<>()));
            if (code.equals("ar") && !self.isEmpty() && onlyAnArticle(f, posOf, weight)) self.clear();
            if (code.equals("ko") && onlyAPlural(f, posOf)) self.clear();
            rest.removeAll(self);
            // Tables of pronouns and articles list each other as forms ("ik" under "zijn"): such a word is itself.
            if (!self.isEmpty()) rest.removeIf(l -> CLOSED.containsAll(posOf.getOrDefault(l, Set.of("v"))));
            // "bardziej" is no form of the thirty adjectives compared with it.
            if (!self.isEmpty() && rest.size() > 12) rest.clear();
            // A lemma that has no entry of its own is a dead end; keep it only when there is nothing else.
            if (rest.stream().anyMatch(weight::containsKey)) rest.removeIf(l -> !weight.containsKey(l));
            else if (!self.isEmpty()) rest.clear();
            rest.sort(Comparator.comparingInt((String l) -> -weight.getOrDefault(l, 0)));
            if (rest.size() > 4) rest = rest.subList(0, 4);
            int own = self.stream().mapToInt(l -> weight.getOrDefault(l, 0)).max().orElse(0);
            // "era" is rather a form of "ser" than the noun: the other word says far more. "jest" has an entry only because
            // it is a form of the verb "być": the same part of speech.
            Set<String> ownPos = new HashSet<>();
            self.forEach(l -> ownPos.addAll(posOf.getOrDefault(l, Set.of())));
            String best = rest.isEmpty() ? null : rest.get(0);
            // "مدرسة" (school) is also the feminine of "مدرس" (teacher), but not first of all.
            boolean feminine = code.equals("ar") && f.equals(best + "ة");
            boolean other = best != null && (weight.getOrDefault(best, 0) > FAR_MORE * own
                || (!feminine && weight.getOrDefault(best, 0) >= own && posOf.getOrDefault(best, Set.of()).containsAll(ownPos)));
            List<String> all = new ArrayList<>(other ? rest : self);
            all.addAll(other ? self : rest);
            String first = FIRST.getOrDefault(code, Map.of()).get(f);
            if (first != null) { all.remove(first); all.add(0, first); }
            if (all.isEmpty() || (!list && all.equals(List.of(f)))) continue;
            out.put(f, all);
        }
        List<String> sorted = new ArrayList<>(out.keySet());
        sorted.sort((a, b) -> Arrays.compareUnsigned(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8)));
        long raw = 0;
        try (OutputStream w = new BufferedOutputStream(new GZIPOutputStream(new FileOutputStream(args[2])) { { def.setLevel(9); } })) {
            for (String f : sorted) {
                List<String> l = out.get(f);
                byte[] line = (f + "\t" + (l.equals(List.of(f)) ? "" : String.join("|", l)) + "\n").getBytes(StandardCharsets.UTF_8);
                raw += line.length;
                w.write(line);
            }
        }
        System.out.println(code + ": " + sorted.size() + " forms -> " + args[2] + " (" + new File(args[2]).length() + " bytes, " + raw + " unpacked)");
    }

    /** Whether the Korean headword [f] is another one with the plural 들 after it ("사람들", "사람"), which the app takes off itself. */
    static boolean onlyAPlural(String f, Map<String, Set<String>> posOf) {
        Set<String> bare = f.length() > 2 && f.endsWith("들") ? posOf.getOrDefault(f.substring(0, f.length() - 1), Set.of()) : Set.of();
        return bare.contains("n") || bare.contains("pron");
    }

    /** Words that begin with the Arabic article and mean something of their own with it. */
    static final Set<String> ARTICLE_BELONGS = Set.of("الله", "الذي", "التي", "الذين", "اللذان", "اللذين", "اللتان", "اللتين", "اللاتي", "اللواتي", "الآن", "اليوم");

    /**
     * Whether the Arabic headword [f] is another one with "the" before it ("الكتاب", "كتاب"): the app takes the article off
     * itself, so both spellings count as one word. A verb that begins with the same letters ("التقى") isn't, nor a name that is known better than the word ("القاهرة").
     */
    static boolean onlyAnArticle(String f, Map<String, Set<String>> posOf, Map<String, Integer> weight) {
        if (!f.startsWith("ال") || f.length() < 4 || ARTICLE_BELONGS.contains(f)) return false;
        Set<String> own = posOf.getOrDefault(f, Set.of()), bare = posOf.getOrDefault(f.substring(2), Set.of());
        if (own.contains("v")) return false;
        // "الكتاب" has an entry as a name, the Koran; a text that says it mostly means the book.
        if (own.contains("name")) return bare.contains("n") && weight.getOrDefault(f.substring(2), 0) > weight.getOrDefault(f, 0);
        return own.stream().anyMatch(bare::contains);
    }

    /** Adds the simplified characters that only occur in words ("说" from "说话" -> "說話"), each with its commonest traditional one. */
    static void simplifiedCharacters(Map<String, LinkedHashSet<String>> forms) {
        Map<String, Map<String, Integer>> seen = new HashMap<>();
        forms.forEach((simplified, all) -> {
            String traditional = all.iterator().next();
            if (simplified.length() != traditional.length()) return;
            for (int i = 0; i < simplified.length(); i++) {
                if (simplified.charAt(i) == traditional.charAt(i) || Character.isSurrogate(simplified.charAt(i))) continue;
                seen.computeIfAbsent(simplified.substring(i, i + 1), k -> new HashMap<>()).merge(traditional.substring(i, i + 1), 1, Integer::sum);
            }
        });
        seen.forEach((c, counts) -> {
            String commonest = Collections.max(counts.entrySet(), Map.Entry.comparingByValue()).getKey();
            forms.computeIfAbsent(c, k -> new LinkedHashSet<>()).add(commonest);
        });
    }

    /** How many times more another word's entries must say before it goes ahead of the form's own entry. */
    static final int FAR_MORE = 3;

    /** Just enough JSON: lists, strings, numbers, literals and objects (as maps). */
    static final class Json {
        private final String s;
        private int i;
        Json(String s) { this.s = s; if (s.startsWith("\uFEFF")) i = 1; }

        static int length(Object v) {
            if (v instanceof String t) return t.length();
            if (v instanceof List<?> l) return l.stream().mapToInt(Json::length).sum();
            if (v instanceof Map<?, ?> m) return m.containsKey("content") ? length(m.get("content")) : 0;
            return 0;
        }

        private void space() { while (i < s.length() && s.charAt(i) <= ' ') i++; }

        Object value() {
            space();
            char c = s.charAt(i);
            if (c == '"') return string();
            if (c == '[') {
                List<Object> out = new ArrayList<>();
                i++;
                for (space(); s.charAt(i) != ']'; space()) { if (s.charAt(i) == ',') i++; else out.add(value()); }
                i++;
                return out;
            }
            if (c == '{') {
                Map<String, Object> out = new HashMap<>();
                i++;
                for (space(); s.charAt(i) != '}'; space()) {
                    if (s.charAt(i) == ',') { i++; continue; }
                    String k = string();
                    space();
                    i++; // :
                    out.put(k, value());
                }
                i++;
                return out;
            }
            int from = i;
            while (i < s.length() && ",]} \n\r\t".indexOf(s.charAt(i)) < 0) i++;
            return s.substring(from, i);
        }

        private String string() {
            StringBuilder b = new StringBuilder();
            for (i++; s.charAt(i) != '"'; i++) {
                char c = s.charAt(i);
                if (c != '\\') { b.append(c); continue; }
                c = s.charAt(++i);
                switch (c) {
                    case 'n' -> b.append('\n');
                    case 't' -> b.append('\t');
                    case 'r' -> b.append('\r');
                    case 'b' -> b.append('\b');
                    case 'f' -> b.append('\f');
                    case 'u' -> { b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16)); i += 4; }
                    default -> b.append(c);
                }
            }
            i++;
            return b.toString();
        }
    }
}
