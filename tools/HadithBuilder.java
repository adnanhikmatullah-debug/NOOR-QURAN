// ============================================================================
//  HadithBuilder.java  -  builds a hadith/<id>/ folder for the Noor site.
//
//  Run it (Java 11 or newer, no libraries, no build step):
//
//      java tools/HadithBuilder.java list                 what is available / built
//      java tools/HadithBuilder.java muslim               build one collection
//      java tools/HadithBuilder.java bukhari muslim abudawud
//      java tools/HadithBuilder.java all                  build every collection
//
//  Options:
//      --out DIR        where the "hadith" folder lives        (default: hadith)
//      --source DIR     read <edition>.json files from a local folder instead of the internet
//      --langs a,b,c    editions to merge, default ara,eng,ben (Arabic, English, Bangla)
//      --no-grades      do not store the hadith grading (Sahih / Hasan / Da'if) labels
//
//  Output (exactly what index.html reads - same method for every collection):
//      hadith/collections.json                  the shelf (kept up to date by this tool)
//      hadith/<id>/index.json                   the books (chapters) of the collection
//      hadith/<id>/b<book>-<part>.json          at most 150 hadith each:
//                                               [number, arabic, english, bangla, grades?]
//
//  Data source: the open "fawazahmed0/hadith-api" dataset (Unlicense / public domain),
//  downloaded through the jsDelivr CDN with GitHub raw as a fallback.
// ============================================================================
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;

public class HadithBuilder {

    static final int CHUNK = 150;
    static final String[] BASES = {
        "https://cdn.jsdelivr.net/gh/fawazahmed0/hadith-api@1/editions/",
        "https://raw.githubusercontent.com/fawazahmed0/hadith-api/1/editions/",
        "https://fastly.jsdelivr.net/gh/fawazahmed0/hadith-api@1/editions/"
    };

    // ---------------------------------------------------------------- catalogue
    record Meta(String id, String name, String ar, String author, String era, String accent, String verify) {}

    static final List<Meta> CATALOG = List.of(
        new Meta("bukhari",  "Sahih al-Bukhari",  "صحيح البخاري",  "Imam Muhammad al-Bukhari",    "d. 256 AH (870 CE)", "#c9a227", "https://sunnah.com/bukhari:{n}"),
        new Meta("muslim",   "Sahih Muslim",      "صحيح مسلم",     "Imam Muslim ibn al-Hajjaj",   "d. 261 AH (875 CE)", "#1fae7a", "https://sunnah.com/muslim:{n}"),
        new Meta("abudawud", "Sunan Abi Dawud",   "سنن أبي داود",  "Imam Abu Dawud as-Sijistani", "d. 275 AH (889 CE)", "#4a90d9", "https://sunnah.com/abudawud:{n}"),
        new Meta("tirmidhi", "Jami' at-Tirmidhi", "جامع الترمذي",  "Imam Abu Isa at-Tirmidhi",    "d. 279 AH (892 CE)", "#9b7bd6", "https://sunnah.com/tirmidhi:{n}"),
        new Meta("nasai",    "Sunan an-Nasa'i",   "سنن النسائي",   "Imam Ahmad an-Nasa'i",        "d. 303 AH (915 CE)", "#e0825a", "https://sunnah.com/nasai:{n}"),
        new Meta("ibnmajah", "Sunan Ibn Majah",   "سنن ابن ماجه",  "Imam Ibn Majah",              "d. 273 AH (887 CE)", "#36b5c9", "https://sunnah.com/ibnmajah:{n}"),
        new Meta("malik",    "Muwatta Malik",     "موطأ مالك",     "Imam Malik ibn Anas",         "d. 179 AH (795 CE)", "#d6709a", "https://sunnah.com/malik:{n}"),
        new Meta("nawawi",   "Forty Hadith of an-Nawawi", "الأربعون النووية", "Imam an-Nawawi",    "d. 676 AH (1277 CE)", "#9bc84a", ""),
        new Meta("qudsi",    "Forty Hadith Qudsi","الأربعون القدسية", "",                          "",                   "#e6c765", ""),
        new Meta("dehlawi",  "Forty Hadith of Shah Waliullah Dehlawi", "أربعون الدهلوي", "Shah Waliullah Dehlawi", "", "#7fb3a3", "")
    );

    // ---------------------------------------------------------------- options
    static Path outDir = Paths.get("hadith");
    static Path sourceDir = null;
    static String[] langs = {"ara", "eng", "ben"};
    static boolean grades = true;
    static final HttpClient HTTP = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(20)).build();

    public static void main(String[] args) throws Exception {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            switch (a) {
                case "--out":       outDir = Paths.get(need(args, ++i, a)); break;
                case "--source":    sourceDir = Paths.get(need(args, ++i, a)); break;
                case "--langs":     langs = need(args, ++i, a).split(","); break;
                case "--no-grades": grades = false; break;
                case "-h": case "--help": usage(); return;
                default:
                    if (a.startsWith("--")) { System.err.println("Unknown option " + a); usage(); System.exit(2); }
                    ids.add(a.toLowerCase(Locale.ROOT));
            }
        }
        if (ids.isEmpty()) { usage(); return; }
        if (ids.contains("list")) { list(); return; }
        if (ids.contains("all")) { ids.clear(); for (Meta m : CATALOG) ids.add(m.id()); }

        int failed = 0;
        for (String id : ids) {
            try { build(id); }
            catch (Exception e) { failed++; System.err.println("  FAILED " + id + ": " + e.getMessage()); }
        }
        if (failed > 0) System.exit(1);
    }

    static String need(String[] a, int i, String opt) {
        if (i >= a.length) { System.err.println(opt + " needs a value"); System.exit(2); }
        return a[i];
    }

    static void usage() {
        System.out.println("Usage: java tools/HadithBuilder.java <id ...|all|list> [--out DIR] [--source DIR] [--langs ara,eng,ben] [--no-grades]");
        System.out.print("Collections: ");
        for (Meta m : CATALOG) System.out.print(m.id() + " ");
        System.out.println();
    }

    static void list() throws IOException {
        System.out.printf("%-10s %-42s %s%n", "id", "name", "status");
        for (Meta m : CATALOG) {
            Path idx = outDir.resolve(m.id()).resolve("index.json");
            System.out.printf("%-10s %-42s %s%n", m.id(), m.name(), Files.exists(idx) ? "built" : "-");
        }
    }

    // ---------------------------------------------------------------- build one collection
    static void build(String id) throws Exception {
        if (!id.matches("[a-z0-9_-]+")) throw new IllegalArgumentException("bad id (use a-z, 0-9, - or _)");
        Meta meta = CATALOG.stream().filter(m -> m.id().equals(id)).findFirst()
            .orElse(new Meta(id, titleCase(id), "", "", "", "#c9a227", ""));
        System.out.println(">> " + meta.name() + "  (" + id + ")");

        Map<String, Edition> eds = new LinkedHashMap<>();
        for (String l : langs) {
            Edition e = loadEdition(l.trim() + "-" + id);
            if (e == null) System.out.println("  - no " + l.trim() + " edition for " + id + " - skipped");
            else { eds.put(l.trim(), e); System.out.println("  - " + l.trim() + ": " + e.hadiths.size() + " hadith"); }
        }
        if (eds.isEmpty()) throw new IOException("no edition could be downloaded (check the name, or your internet)");

        Edition ara = eds.get("ara"), eng = eds.get("eng"), ben = eds.get("ben");
        Edition base = ara != null ? ara : eng != null ? eng : ben != null ? ben : eds.values().iterator().next();
        Edition nameSrc = eng != null ? eng : base;

        Map<String, Hd> mEng = index(eng), mBen = index(ben), mAra = index(ara);

        // group the hadith into books
        TreeMap<Integer, List<Object[]>> books = new TreeMap<>();   // book -> rows, each {double number, row List}
        for (Hd h : base.hadiths) {
            String key = fmt(h.num);
            Hd a = mAra.get(key), e = mEng.get(key), b = mBen.get(key);
            int book = base.bookFor(h);
            List<Object> row = new ArrayList<>(5);
            row.add(h.num);
            row.add(a != null ? clean(a.text) : "");
            row.add(e != null ? clean(e.text) : "");
            row.add(b != null ? clean(b.text) : "");
            if (grades) {
                List<String[]> g = !h.grades.isEmpty() ? h.grades : e != null ? e.grades : a != null ? a.grades : List.of();
                if (!g.isEmpty()) {
                    List<Object> gl = new ArrayList<>();
                    for (int i = 0; i < Math.min(4, g.size()); i++) gl.add(new ArrayList<Object>(List.of(g.get(i)[0], g.get(i)[1])));
                    row.add(gl);
                }
            }
            books.computeIfAbsent(book, k -> new ArrayList<>()).add(new Object[]{h.num, row});
        }

        // write the folder
        Path dir = outDir.resolve(id);
        Files.createDirectories(dir);
        Pattern old = Pattern.compile("b\\d+-\\d+\\.json|index\\.json");
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) if (old.matcher(p.getFileName().toString()).matches()) Files.delete(p);
        }

        List<Object> bookIdx = new ArrayList<>();
        int total = 0, files = 0;
        long bytes = 0;
        for (Map.Entry<Integer, List<Object[]>> be : books.entrySet()) {
            int n = be.getKey();
            List<Object[]> rows = be.getValue();
            rows.sort(Comparator.comparingDouble(o -> (Double) o[0]));
            List<Object> fl = new ArrayList<>(), fn = new ArrayList<>();
            for (int s = 0, part = 1; s < rows.size(); s += CHUNK, part++) {
                List<Object> chunk = new ArrayList<>();
                for (int i = s; i < Math.min(rows.size(), s + CHUNK); i++) chunk.add(rows.get(i)[1]);
                String fname = "b" + n + "-" + part + ".json";
                StringBuilder sb = new StringBuilder();
                Json.write(sb, chunk);
                byte[] data = sb.toString().getBytes(StandardCharsets.UTF_8);
                Files.write(dir.resolve(fname), data);
                bytes += data.length; files++;
                fl.add(fname);
                fn.add(rows.get(s)[0]);
            }
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("n", n);
            b.put("en", nameSrc.sections.getOrDefault(n, base.sections.getOrDefault(n, "Book " + n)));
            b.put("c", rows.size());
            b.put("s", CHUNK);
            b.put("f", fl);
            b.put("fn", fn);
            b.put("first", rows.get(0)[0]);
            b.put("last", rows.get(rows.size() - 1)[0]);
            bookIdx.add(b);
            total += rows.size();
        }

        Map<String, Object> coll = new LinkedHashMap<>();
        coll.put("name", meta.name()); coll.put("ar", meta.ar());
        coll.put("author", meta.author()); coll.put("era", meta.era());
        Map<String, Object> idx = new LinkedHashMap<>();
        idx.put("collection", coll);
        idx.put("books", bookIdx);
        StringBuilder sb = new StringBuilder();
        Json.write(sb, idx);
        Files.write(dir.resolve("index.json"), sb.toString().getBytes(StandardCharsets.UTF_8));

        updateManifest(meta, total, bookIdx.size());
        System.out.printf("  OK %,d hadith, %d books, %d files, %.1f MB  ->  %s%n",
            total, bookIdx.size(), files + 1, bytes / 1048576.0, dir);
    }

    // ---------------------------------------------------------------- collections.json
    @SuppressWarnings("unchecked")
    static void updateManifest(Meta meta, int count, int bookCount) throws IOException {
        Files.createDirectories(outDir);
        Path mp = outDir.resolve("collections.json");
        List<Object> list = new ArrayList<>();
        if (Files.exists(mp)) {
            try {
                Object o = Json.parse(Files.readString(mp, StandardCharsets.UTF_8));
                if (o instanceof Map && ((Map<String, Object>) o).get("collections") instanceof List)
                    o = ((Map<String, Object>) o).get("collections");
                if (o instanceof List) list.addAll((List<Object>) o);
            } catch (Exception e) {
                System.out.println("  - existing collections.json could not be read - a new one is written");
            }
        }
        Map<String, Object> entry = null;
        for (Object o : list) {
            if (o instanceof Map && meta.id().equals(((Map<String, Object>) o).get("id"))) { entry = (Map<String, Object>) o; break; }
        }
        if (entry == null) { entry = new LinkedHashMap<>(); entry.put("id", meta.id()); list.add(entry); }
        entry.putIfAbsent("folder", meta.id());
        entry.putIfAbsent("name", meta.name());
        if (!meta.ar().isEmpty())     entry.putIfAbsent("ar", meta.ar());
        if (!meta.author().isEmpty()) entry.putIfAbsent("author", meta.author());
        if (!meta.era().isEmpty())    entry.putIfAbsent("era", meta.era());
        entry.putIfAbsent("accent", meta.accent());
        if (!meta.verify().isEmpty()) entry.putIfAbsent("verifyUrl", meta.verify());
        entry.put("count", count);
        entry.put("books", bookCount);

        List<String> order = new ArrayList<>();
        for (Meta m : CATALOG) order.add(m.id());
        list.sort(Comparator.comparingInt(o -> {
            int i = order.indexOf(String.valueOf(o instanceof Map ? ((Map<String, Object>) o).get("id") : ""));
            return i < 0 ? 999 : i;
        }));
        StringBuilder sb = new StringBuilder();
        Json.write(sb, list);
        Files.write(mp, sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    // ---------------------------------------------------------------- reading editions
    static final class Hd {
        double num; String text = ""; int refBook = -1; List<String[]> grades = new ArrayList<>();
    }

    static final class Edition {
        String name = "";
        TreeMap<Integer, String> sections = new TreeMap<>();
        TreeMap<Integer, double[]> ranges = new TreeMap<>();
        List<Hd> hadiths = new ArrayList<>();

        int bookFor(Hd h) {
            if (h.refBook >= 0 && sections.containsKey(h.refBook)) return h.refBook;
            for (Map.Entry<Integer, double[]> r : ranges.entrySet())
                if (h.num >= r.getValue()[0] && h.num <= r.getValue()[1]) return r.getKey();
            if (sections.isEmpty()) return h.refBook > 0 ? h.refBook : 1;
            int best = sections.firstKey();
            for (Map.Entry<Integer, double[]> r : ranges.entrySet()) if (r.getValue()[0] <= h.num) best = r.getKey();
            return best;
        }
    }

    @SuppressWarnings("unchecked")
    static Edition parseEdition(Object root) {
        Map<String, Object> m = (Map<String, Object>) root;
        Edition e = new Edition();
        Object mo = m.get("metadata");
        if (mo instanceof Map) {
            Map<String, Object> meta = (Map<String, Object>) mo;
            if (meta.get("name") instanceof String) e.name = (String) meta.get("name");
            if (meta.get("section") instanceof Map)
                for (Map.Entry<String, Object> s : ((Map<String, Object>) meta.get("section")).entrySet()) {
                    Integer k = intOrNull(s.getKey());
                    if (k != null && s.getValue() instanceof String && !((String) s.getValue()).isBlank()) e.sections.put(k, ((String) s.getValue()).trim());
                }
            Object det = meta.get("section_detail") != null ? meta.get("section_detail") : meta.get("section_details");
            if (det instanceof Map)
                for (Map.Entry<String, Object> s : ((Map<String, Object>) det).entrySet()) {
                    Integer k = intOrNull(s.getKey());
                    if (k == null || !(s.getValue() instanceof Map)) continue;
                    Map<String, Object> d = (Map<String, Object>) s.getValue();
                    if (d.get("hadithnumber_first") instanceof Number && d.get("hadithnumber_last") instanceof Number)
                        e.ranges.put(k, new double[]{((Number) d.get("hadithnumber_first")).doubleValue(), ((Number) d.get("hadithnumber_last")).doubleValue()});
                }
        }
        Object ho = m.get("hadiths");
        if (!(ho instanceof List)) throw new IllegalArgumentException("unexpected file layout (no \"hadiths\" list)");
        for (Object o : (List<Object>) ho) {
            if (!(o instanceof Map)) continue;
            Map<String, Object> hm = (Map<String, Object>) o;
            if (!(hm.get("hadithnumber") instanceof Number)) continue;
            Hd h = new Hd();
            h.num = ((Number) hm.get("hadithnumber")).doubleValue();
            if (hm.get("text") instanceof String) h.text = (String) hm.get("text");
            if (hm.get("reference") instanceof Map && ((Map<String, Object>) hm.get("reference")).get("book") instanceof Number)
                h.refBook = ((Number) ((Map<String, Object>) hm.get("reference")).get("book")).intValue();
            if (hm.get("grades") instanceof List)
                for (Object g : (List<Object>) hm.get("grades"))
                    if (g instanceof Map) {
                        Object gn = ((Map<String, Object>) g).get("name"), gg = ((Map<String, Object>) g).get("grade");
                        if (gn instanceof String && gg instanceof String && !((String) gg).isBlank()) h.grades.add(new String[]{((String) gn).trim(), ((String) gg).trim()});
                    }
            e.hadiths.add(h);
        }
        return e;
    }

    static Map<String, Hd> index(Edition e) {
        Map<String, Hd> m = new HashMap<>();
        if (e != null) for (Hd h : e.hadiths) m.putIfAbsent(fmt(h.num), h);
        return m;
    }

    static Edition loadEdition(String name) throws Exception {
        String text = null;
        if (sourceDir != null) {
            for (String f : new String[]{name + ".min.json", name + ".json"}) {
                Path p = sourceDir.resolve(f);
                if (Files.exists(p)) { text = Files.readString(p, StandardCharsets.UTF_8); break; }
            }
        } else {
            text = download(name);
        }
        if (text == null) return null;
        return parseEdition(Json.parse(text));
    }

    /** Tries each mirror and each file name; null = this edition does not exist (404 everywhere). */
    static String download(String name) throws Exception {
        boolean anyError = false;
        for (String base : BASES) {
            for (String file : new String[]{name + ".min.json", name + ".json"}) {
                String url = base + file;
                for (int attempt = 1; attempt <= 3; attempt++) {
                    try {
                        HttpResponse<byte[]> r = HTTP.send(
                            HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(4)).GET().build(),
                            HttpResponse.BodyHandlers.ofByteArray());
                        if (r.statusCode() == 200) {
                            System.out.printf("  download %s (%.1f MB)%n", file, r.body().length / 1048576.0);
                            return new String(r.body(), StandardCharsets.UTF_8);
                        }
                        if (r.statusCode() == 404) break;                    // try the next file name / mirror
                        anyError = true;
                        if (r.statusCode() < 500 && r.statusCode() != 429) break;
                    } catch (IOException | InterruptedException ex) {
                        anyError = true;
                    }
                    Thread.sleep(1500L * attempt);
                }
            }
        }
        if (anyError) throw new IOException("could not download " + name + " (network problem?)");
        return null;
    }

    // ---------------------------------------------------------------- small helpers
    static Integer intOrNull(String s) { try { return Integer.valueOf(s.trim()); } catch (Exception e) { return null; } }
    static String clean(String t) { return t == null ? "" : t.replace("\r\n", "\n").trim(); }
    static String fmt(double d) { return (d == Math.rint(d) && Math.abs(d) < 1e15) ? Long.toString((long) d) : Double.toString(d); }
    static String titleCase(String id) { return id.isEmpty() ? id : Character.toUpperCase(id.charAt(0)) + id.substring(1); }

    // ---------------------------------------------------------------- tiny JSON reader / writer
    static final class Json {
        private final String s; private int i;
        private Json(String s) { this.s = s.startsWith("\uFEFF") ? s.substring(1) : s; }

        static Object parse(String text) {
            Json j = new Json(text); j.ws();
            Object v = j.value(); j.ws();
            if (j.i < j.s.length()) throw j.err("trailing characters");
            return v;
        }
        private RuntimeException err(String m) { return new IllegalArgumentException("bad JSON at " + i + ": " + m); }
        private void ws() { while (i < s.length() && s.charAt(i) <= ' ') i++; }
        private Object value() {
            if (i >= s.length()) throw err("unexpected end");
            char c = s.charAt(i);
            switch (c) {
                case '{': return object();
                case '[': return array();
                case '"': return string();
                case 't': lit("true");  return Boolean.TRUE;
                case 'f': lit("false"); return Boolean.FALSE;
                case 'n': lit("null");  return null;
                default:  return number();
            }
        }
        private void lit(String w) { if (!s.startsWith(w, i)) throw err("expected " + w); i += w.length(); }
        private Map<String, Object> object() {
            Map<String, Object> m = new LinkedHashMap<>();
            i++; ws();
            if (s.charAt(i) == '}') { i++; return m; }
            for (;;) {
                ws(); String k = string(); ws();
                if (s.charAt(i++) != ':') throw err("expected ':'");
                ws(); m.put(k, value()); ws();
                char c = s.charAt(i++);
                if (c == '}') return m;
                if (c != ',') throw err("expected ',' or '}'");
            }
        }
        private List<Object> array() {
            List<Object> l = new ArrayList<>();
            i++; ws();
            if (s.charAt(i) == ']') { i++; return l; }
            for (;;) {
                ws(); l.add(value()); ws();
                char c = s.charAt(i++);
                if (c == ']') return l;
                if (c != ',') throw err("expected ',' or ']'");
            }
        }
        private String string() {
            if (s.charAt(i) != '"') throw err("expected string");
            StringBuilder b = new StringBuilder();
            i++;
            for (;;) {
                char c = s.charAt(i++);
                if (c == '"') return b.toString();
                if (c != '\\') { b.append(c); continue; }
                char e = s.charAt(i++);
                switch (e) {
                    case 'n': b.append('\n'); break;
                    case 't': b.append('\t'); break;
                    case 'r': b.append('\r'); break;
                    case 'b': b.append('\b'); break;
                    case 'f': b.append('\f'); break;
                    case 'u': b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
                    default:  b.append(e);
                }
            }
        }
        private Double number() {
            int st = i;
            while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
            if (st == i) throw err("unexpected character '" + s.charAt(i) + "'");
            return Double.valueOf(s.substring(st, i));
        }

        // ---- writer (compact; non-ASCII stays as real UTF-8 so Arabic / Bangla files stay small)
        @SuppressWarnings("unchecked")
        static void write(StringBuilder b, Object o) {
            if (o == null) b.append("null");
            else if (o instanceof String) quote(b, (String) o);
            else if (o instanceof Double || o instanceof Float) b.append(fmt(((Number) o).doubleValue()));
            else if (o instanceof Number || o instanceof Boolean) b.append(o);
            else if (o instanceof Map) {
                b.append('{'); boolean first = true;
                for (Map.Entry<String, Object> e : ((Map<String, Object>) o).entrySet()) {
                    if (!first) b.append(','); first = false;
                    quote(b, e.getKey()); b.append(':'); write(b, e.getValue());
                }
                b.append('}');
            } else if (o instanceof String[]) {
                write(b, Arrays.asList((Object[]) o));
            } else if (o instanceof List) {
                b.append('['); boolean first = true;
                for (Object x : (List<Object>) o) { if (!first) b.append(','); first = false; write(b, x); }
                b.append(']');
            } else quote(b, String.valueOf(o));
        }
        private static void quote(StringBuilder b, String t) {
            b.append('"');
            for (int k = 0; k < t.length(); k++) {
                char c = t.charAt(k);
                switch (c) {
                    case '"':  b.append("\\\""); break;
                    case '\\': b.append("\\\\"); break;
                    case '\n': b.append("\\n");  break;
                    case '\r': b.append("\\r");  break;
                    case '\t': b.append("\\t");  break;
                    default:
                        if (c < 0x20 || c == '\u2028' || c == '\u2029') b.append(String.format("\\u%04x", (int) c));
                        else b.append(c);
                }
            }
            b.append('"');
        }
    }
}
