import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;

/**
 * Builds app/src/main/assets/lemmas-<code>.bin (de, fr, es, it, ru) from michmech/lemmatization-lists lemmatization-<code>.txt
 * (ODbL 1.0; one "lemma<TAB>token" pair per line, CRLF, possibly a UTF-8 BOM).
 *
 * Usage: java tools/BuildLemmas.java <lemmatization-fr.txt> app/src/main/assets/lemmas-fr.bin
 *
 * Output format: gzip of UTF-8 text, one line per distinct form, LF-terminated:
 *   form TAB lemma1 [| lemma2 ...]
 * - form is lowercased (Locale.ROOT); lemmas keep their case (German nouns are capitalised).
 * - lines are sorted by form, comparing the UTF-8 bytes as unsigned (what the reader's binary search uses).
 * - pairs where form equals lemma are dropped; a form with several lemmas keeps them in
 *   source order, de-duplicated, separated by '|'.
 */
public class BuildLemmas {
    public static void main(String[] args) throws Exception {
        Map<String, LinkedHashSet<String>> map = new HashMap<>();
        try (BufferedReader r = Files.newBufferedReader(Paths.get(args[0]), StandardCharsets.UTF_8)) {
            String line;
            boolean first = true;
            while ((line = r.readLine()) != null) {
                if (first) { first = false; if (line.startsWith("\uFEFF")) line = line.substring(1); }
                int tab = line.indexOf('\t');
                if (tab <= 0) continue;
                String lemma = line.substring(0, tab).trim();
                String form = line.substring(tab + 1).trim().toLowerCase(Locale.ROOT);
                if (lemma.isEmpty() || form.isEmpty() || form.equals(lemma)) continue;
                map.computeIfAbsent(form, k -> new LinkedHashSet<>()).add(lemma);
            }
        }
        List<String> forms = new ArrayList<>(map.keySet());
        forms.sort((a, b) -> Arrays.compareUnsigned(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8)));
        try (Writer w = new OutputStreamWriter(new GZIPOutputStream(new FileOutputStream(args[1])) {
            { def.setLevel(9); }
        }, StandardCharsets.UTF_8)) {
            for (String f : forms) {
                w.write(f); w.write('\t'); w.write(String.join("|", map.get(f))); w.write('\n');
            }
        }
        System.out.println(forms.size() + " forms -> " + args[1] + " (" + new File(args[1]).length() + " bytes)");
    }
}
