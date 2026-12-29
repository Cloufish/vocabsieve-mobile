import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;

/**
 * Builds data/cognates/cognates-<code>.bin (de, fr, es, it, ru; downloaded by the app, never shipped in it) from the CogNet v2.0 cognate table processed by
 * FreeLanguageTools/CogNet-processing (cognates.json, decompressed; CC BY-NC-SA 4.0). The JSON is
 * { language: { word: [language codes of its cognates] } }; the table is ASCII (\\u escapes) as Python wrote it.
 *
 * Usage: java -Dfile.encoding=UTF-8 -Xmx4g tools/BuildCognates.java <cognates.json> ../data/cognates
 *
 * Output format, the same as BuildLemmas.java: gzip of UTF-8 text, one line per distinct form, LF-terminated:
 *   form TAB code1 [| code2 ...]
 * - form is lowercased (Locale.ROOT); codes are sorted and de-duplicated (forms that collide after lowercasing are merged).
 * - only codes in SUPPORTED_LANGUAGES other than the language itself are kept; words left with none are skipped,
 *   as are words containing TAB or LF or having no letter.
 * - lines are sorted by form, comparing the UTF-8 bytes as unsigned (what the reader's binary search uses).
 */
public class BuildCognates {
    static final String[] TARGETS = {"de", "fr", "es", "it", "ru"};
    // Keep in step with SUPPORTED_LANGUAGES in lang/Language.kt.
    static final Set<String> SUPPORTED = new HashSet<>(Arrays.asList((
        "de fr es it ru ja zh af sq am ar hy az eu be bn bs bg ca ny co hr cs da nl en eo et tl fi fy gl ka el gu ht ha he hi hu is ig id "
        + "ga jv kn kk km rw ko ku ky lo la lv lt lb mk mg ms ml mt mi mr mn my ne no or ps fa pl pt pa ro sm gd sr st "
        + "sn sd si sk sl so su sw sv tg ta tt te th tr tk uk ur ug uz vi cy xh yi yo zu").split(" ")));

    static String s;
    static int i;

    static void skipWs() {
        while (i < s.length() && " \n\r\t,:".indexOf(s.charAt(i)) >= 0) i++;
    }

    static String str() {
        if (s.charAt(i) != '"') throw new IllegalStateException("string expected at " + i);
        i++;
        StringBuilder b = new StringBuilder();
        while (s.charAt(i) != '"') {
            char c = s.charAt(i++);
            if (c != '\\') { b.append(c); continue; }
            c = s.charAt(i++);
            switch (c) {
                case 'u': b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
                case 'n': b.append('\n'); break;
                case 't': b.append('\t'); break;
                case 'r': b.append('\r'); break;
                case 'b': b.append('\b'); break;
                case 'f': b.append('\f'); break;
                default: b.append(c); // " \ /
            }
        }
        i++;
        return b.toString();
    }

    static boolean hasLetter(String w) {
        return w.codePoints().anyMatch(Character::isLetter);
    }

    public static void main(String[] args) throws Exception {
        s = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.UTF_8);
        Set<String> targets = new HashSet<>(Arrays.asList(TARGETS));
        i = 0;
        skipWs();
        i++; // {
        skipWs();
        while (s.charAt(i) != '}') {
            String lang = str();
            skipWs();
            i++; // {
            skipWs();
            boolean wanted = targets.contains(lang);
            Map<String, TreeSet<String>> map = new HashMap<>();
            while (s.charAt(i) != '}') {
                String word = str();
                skipWs();
                i++; // [
                skipWs();
                List<String> codes = new ArrayList<>();
                while (s.charAt(i) != ']') {
                    if (s.charAt(i) == '"') codes.add(str());
                    else while (s.charAt(i) != ',' && s.charAt(i) != ']') i++; // a bare NaN in the data
                    skipWs();
                }
                i++;
                skipWs();
                if (!wanted) continue;
                String form = word.toLowerCase(Locale.ROOT);
                if (form.indexOf('\t') >= 0 || form.indexOf('\n') >= 0 || !hasLetter(form)) continue;
                TreeSet<String> keep = new TreeSet<>();
                for (String c : codes) if (!c.equals(lang) && SUPPORTED.contains(c)) keep.add(c);
                if (keep.isEmpty()) continue;
                map.computeIfAbsent(form, k -> new TreeSet<>()).addAll(keep);
            }
            i++; // }
            skipWs();
            if (!wanted) continue;
            List<String> forms = new ArrayList<>(map.keySet());
            forms.sort((a, b) -> Arrays.compareUnsigned(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8)));
            File out = new File(args[1], "cognates-" + lang + ".bin");
            try (Writer w = new OutputStreamWriter(new GZIPOutputStream(new FileOutputStream(out)) {
                { def.setLevel(9); }
            }, StandardCharsets.UTF_8)) {
                for (String f : forms) {
                    w.write(f); w.write('\t'); w.write(String.join("|", map.get(f))); w.write('\n');
                }
            }
            System.out.println(lang + ": " + forms.size() + " forms -> " + out + " (" + out.length() + " bytes)");
        }
    }
}
