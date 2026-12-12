import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Payment Gateway dependency + EOL scanner.
 *
 * <p>Gathers, never hardcodes: every version comes from the repo, every support date
 * from endoflife.date, every "latest" from Maven Central or the npm registry, every
 * Expo pin from api.expo.dev. Run from the repo root. Degrades gracefully offline.
 *
 * <p>JDK only, no build step: {@code java .claude/skills/dependency-health/scan.java}
 */
final class Scan {

    static final Path ROOT = Path.of("").toAbsolutePath();
    static final LocalDate TODAY = LocalDate.now();
    // typescript's abbreviated registry document alone is ~9 MB
    static final Duration TIMEOUT = Duration.ofSeconds(30);
    static final String NPM_ABBREVIATED = "application/vnd.npm.install-v1+json; q=1.0, application/json; q=0.8";
    static final HttpClient HTTP = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(12))
            .build();

    static String get(String url) {
        return get(url, null);
    }

    static String get(String url, String accept) {
        try {
            HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(url))
                    .header("User-Agent", "payment-gateway-dep-scan")
                    .timeout(TIMEOUT);
            if (accept != null) {
                req.header("Accept", accept);
            }
            HttpResponse<String> r = HTTP.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return r.statusCode() / 100 == 2 ? r.body() : null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    static Object getJson(String url) {
        return getJson(url, null);
    }

    static Object getJson(String url, String accept) {
        String raw = get(url, accept);
        if (!has(raw)) {
            return null;
        }
        try {
            return Json.parse(raw);
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---------- what the repo declares ----------

    record Artifact(String group, String artifact, String version) {}

    record Pom(String springBoot, String java, List<Artifact> pinned) {}

    static Pom readPom() throws IOException {
        Path p = ROOT.resolve("backend/pom.xml");
        if (!Files.exists(p)) {
            p = ROOT.resolve("pom.xml");
        }
        if (!Files.exists(p)) {
            p = ROOT.resolve("Liftsync-backend/pom.xml");
        }
        if (!Files.exists(p)) {
            return new Pom(null, null, List.of());
        }
        String s = read(p);
        String springBoot = group1("<parent>.*?<artifactId>spring-boot-starter-parent</artifactId>.*?"
                + "<version>([^<]+)</version>", s, Pattern.DOTALL);
        if (springBoot == null) {
            springBoot = group1("<artifactId>spring-boot-dependencies</artifactId>.*?"
                    + "<version>([^<]+)</version>", s, Pattern.DOTALL);
        }
        String java = group1("<java\\.version>([^<]+)</java\\.version>", s, 0);
        if (java == null) {
            java = group1("<maven\\.compiler\\.release>([^<]+)</maven\\.compiler\\.release>", s, 0);
        }
        if (java == null) {
            java = group1("<maven\\.compiler\\.source>([^<]+)</maven\\.compiler\\.source>", s, 0);
        }

        Map<String, String> properties = new HashMap<>();
        String propsBlock = group1("<properties>(.*?)</properties>", s, Pattern.DOTALL);
        if (propsBlock != null) {
            Matcher pm = Pattern.compile("<([a-zA-Z0-9._-]+)>([^<]+)</\\1>").matcher(propsBlock);
            while (pm.find()) {
                properties.put(pm.group(1).strip(), pm.group(2).strip());
            }
        }

        // dependencies carrying an explicit <version> (i.e. not managed by the BOM)
        List<Artifact> pinned = new ArrayList<>();
        Matcher deps = Pattern.compile("<dependency>(.*?)</dependency>", Pattern.DOTALL).matcher(s);
        while (deps.find()) {
            String dep = deps.group(1);
            String g = group1("<groupId>([^<]+)</groupId>", dep, 0);
            String a = group1("<artifactId>([^<]+)</artifactId>", dep, 0);
            String v = group1("<version>([^<]+)</version>", dep, 0);
            if (g != null && a != null && v != null) {
                g = g.strip();
                a = a.strip();
                v = v.strip();
                if (v.startsWith("${") && v.endsWith("}")) {
                    String propKey = v.substring(2, v.length() - 1);
                    v = properties.get(propKey);
                }
                if (v != null && !v.contains("${")) {
                    pinned.add(new Artifact(g, a, v));
                }
            }
        }
        return new Pom(springBoot == null ? null : springBoot.strip(), java == null ? null : java.strip(), pinned);
    }

    /** Container base images and service images across dev, prod and CI: image name -> tags. */
    static Map<String, SortedSet<String>> readImages() throws IOException {
        List<String> files = new ArrayList<>(List.of(
                "docker-compose-dev.yaml", "docker-compose.dev.yml", "docker-compose.yml", "docker-compose.yaml",
                "compose.yaml", "compose.yml", "deploy/docker-compose.yml", "deploy/Dockerfile",
                "backend/Dockerfiles/Dockerfile.dev", "frontend/Dockerfiles/Dockerfile.dev",
                "Liftsync-backend/Dockerfiles/Dockerfile.dev", "Liftsync-frontend/Dockerfiles/Dockerfile.dev"));
        Path workflows = ROOT.resolve(".github/workflows");
        if (Files.isDirectory(workflows)) {
            try (Stream<Path> s = Files.list(workflows)) {
                s.filter(p -> p.toString().endsWith(".yml") || p.toString().endsWith(".yaml"))
                        .forEach(p -> files.add(".github/workflows/" + p.getFileName().toString()));
            }
        }
        Pattern image = Pattern.compile("(?:image:|FROM)\\s+([A-Za-z0-9._/-]+):([A-Za-z0-9._-]+)");
        Map<String, SortedSet<String>> found = new TreeMap<>();
        for (String f : files) {
            Path fp = ROOT.resolve(f);
            if (!Files.exists(fp) || Files.isDirectory(fp)) {
                continue;
            }
            for (String line : read(fp).lines().toList()) {
                Matcher m = image.matcher(line);
                if (m.find()) {
                    found.computeIfAbsent(m.group(1), k -> new TreeSet<>()).add(m.group(2));
                }
            }
        }
        return found;
    }

    // ---------- npm workspaces ----------

    record Module(String name, String pkgName, Path dir, Map<String, String> deps, Map<String, String> devDeps) {
        boolean declares(String pkg) {
            return deps.containsKey(pkg) || devDeps.containsKey(pkg);
        }

        String range(String pkg) {
            return deps.containsKey(pkg) ? deps.get(pkg) : devDeps.get(pkg);
        }

        Set<String> all() {
            Set<String> out = new LinkedHashSet<>(deps.keySet());
            out.addAll(devDeps.keySet());
            return out;
        }
    }

    /** The root's `workspaces` decides what is scanned; without a root package.json, standalone frontend. */
    static List<Module> discoverModules() throws IOException {
        List<Module> modules = new ArrayList<>();
        Path rootPj = ROOT.resolve("package.json");
        if (Files.exists(rootPj)) {
            addModule(modules, ROOT);
            Object ws = obj(Json.parse(read(rootPj))).get("workspaces");
            if (ws != null) {
                List<Object> patterns = ws instanceof List<?> ? list(ws) : list(obj(ws).get("packages"));
                for (Object o : patterns) {
                    String pattern = text(o);
                    if (pattern.endsWith("/*")) {
                        Path parent = ROOT.resolve(pattern.substring(0, pattern.length() - 2));
                        if (Files.isDirectory(parent)) {
                            try (Stream<Path> dirs = Files.list(parent)) {
                                for (Path d : dirs.sorted().toList()) {
                                    addModule(modules, d);
                                }
                            }
                        }
                    } else {
                        addModule(modules, ROOT.resolve(pattern));
                    }
                }
            }
        }
        if (modules.isEmpty()) {
            for (String sub : List.of("frontend", "Liftsync-frontend")) {
                Path p = ROOT.resolve(sub);
                if (Files.exists(p.resolve("package.json"))) {
                    addModule(modules, p);
                }
            }
        }
        return modules;
    }

    static void addModule(List<Module> modules, Path dir) throws IOException {
        Path pj = dir.resolve("package.json");
        if (!Files.exists(pj)) {
            return;
        }
        Map<String, Object> d = obj(Json.parse(read(pj)));
        Map<String, String> deps = new LinkedHashMap<>();
        Map<String, String> dev = new LinkedHashMap<>();
        obj(d.get("dependencies")).forEach((k, v) -> deps.put(k, String.valueOf(v)));
        obj(d.get("devDependencies")).forEach((k, v) -> dev.put(k, String.valueOf(v)));
        String name = dir.equals(ROOT) ? "root"
                : dir.getFileName().toString().toLowerCase(Locale.ROOT).replaceFirst("^(?:liftsync-|gateway-)", "");
        modules.add(new Module(name, text(d.get("name")), dir, deps, dev));
    }

    static final Map<Path, Map<String, Object>> MANIFESTS = new ConcurrentHashMap<>();

    /** Node's lookup: the module's own node_modules first, then the hoisted root — a workspace can shadow it. */
    static Path installedDir(Module m, String pkg) {
        List<Path> bases = m.dir().equals(ROOT) ? List.of(ROOT) : List.of(m.dir(), ROOT);
        for (Path base : bases) {
            Path dir = base.resolve("node_modules").resolve(pkg);
            if (Files.exists(dir.resolve("package.json"))) {
                return dir;
            }
        }
        return null;
    }

    static Map<String, Object> manifest(Path dir) {
        if (dir == null) {
            return null;
        }
        return MANIFESTS.computeIfAbsent(dir, d -> {
            try {
                return obj(Json.parse(read(d.resolve("package.json"))));
            } catch (Exception e) {
                return Map.of();
            }
        });
    }

    static String installedVersion(Module m, String pkg) {
        Map<String, Object> mf = manifest(installedDir(m, pkg));
        return mf == null ? null : nonEmpty(mf.get("version"));
    }

    record Holder(String parent, String range) {}

    /** Every range a third-party direct dependency itself declares for another direct dependency. */
    static Map<String, List<Holder>> holders(List<Module> modules, Set<String> direct, Set<String> workspacePackages) {
        Map<String, Set<Holder>> found = new HashMap<>();
        for (Module m : modules) {
            for (String pkg : m.all()) {
                if (workspacePackages.contains(pkg)) {
                    continue;
                }
                Map<String, Object> mf = manifest(installedDir(m, pkg));
                if (mf == null) {
                    continue;
                }
                for (String section : List.of("dependencies", "peerDependencies")) {
                    obj(mf.get(section)).forEach((dep, range) -> {
                        if (direct.contains(dep) && !dep.equals(pkg)) {
                            found.computeIfAbsent(dep, k -> new LinkedHashSet<>())
                                    .add(new Holder(pkg, String.valueOf(range)));
                        }
                    });
                }
            }
        }
        Map<String, List<Holder>> out = new HashMap<>();
        found.forEach((k, v) -> out.put(k, new ArrayList<>(v)));
        return out;
    }

    // ---------- support / EOL data ----------

    static final Map<String, String> EOL_PRODUCTS = new LinkedHashMap<>();

    static {
        for (String slug : List.of("eclipse-temurin", "spring-boot", "spring-framework", "nodejs", "postgresql",
                "mysql", "redis", "rabbitmq", "apache-kafka", "react", "nginx", "react-native", "android", "ios",
                "kotlin", "gradle")) {
            EOL_PRODUCTS.put(slug, slug);
        }
    }

    /** Container image name (last path segment) -> endoflife.date slug. */
    static final Map<String, String> IMAGE_SLUGS = Map.of(
            "postgres", "postgresql",
            "postgresql", "postgresql",
            "mysql", "mysql",
            "node", "nodejs",
            "redis", "redis",
            "rabbitmq", "rabbitmq",
            "nginx", "nginx",
            "kafka", "apache-kafka");

    static List<Object> eolFor(String product) {
        Map<String, Object> d = obj(getJson("https://endoflife.date/api/v1/products/" + product));
        if (!d.containsKey("result")) {
            return null;
        }
        return list(obj(d.get("result")).get("releases"));
    }

    /**
     * Find the release cycle a version belongs to.
     *
     * <p>Handles both a precise pin (8.4.7 -> cycle 8.4) and a bare major tag
     * (redis:7 -> the newest 7.x cycle), which is how most image tags are written.
     */
    static Map<String, Object> matchCycle(List<Object> releases, String version) {
        if (releases == null || releases.isEmpty() || !has(version)) {
            return null;
        }
        String v = version.replaceFirst("^v+", "");
        if (!startsWithDigit(v)) {
            return null;                     // e.g. nginx:alpine — no version in the tag
        }
        Map<String, Object> best = null;
        for (Object o : releases) {
            Map<String, Object> rel = obj(o);
            String name = text(rel.get("name"));
            if (v.equals(name) || v.startsWith(name + ".") || v.startsWith(name + "-")) {
                if (best == null || name.length() > text(best.get("name")).length()) {
                    best = rel;
                }
            }
        }
        if (best != null) {
            return best;
        }
        // bare major: take the newest cycle under that major
        if (!v.contains(".")) {
            Map<String, Object> newest = null;
            for (Object o : releases) {
                Map<String, Object> rel = obj(o);
                String name = text(rel.get("name"));
                int dot = name.indexOf('.');
                if (!(dot < 0 ? name : name.substring(0, dot)).equals(v)) {
                    continue;
                }
                if (newest == null
                        || text(rel.get("releaseDate")).compareTo(text(newest.get("releaseDate"))) >= 0) {
                    newest = rel;
                }
            }
            return newest;
        }
        return null;
    }

    /** endoflife.date's android cycles are OS releases; the API level sits in custom.apiVersion. */
    static Map<String, Object> androidCycle(List<Object> releases, String apiLevel) {
        if (releases == null || !has(apiLevel)) {
            return null;
        }
        for (Object o : releases) {
            Map<String, Object> rel = obj(o);
            Object api = obj(rel.get("custom")).get("apiVersion");
            String s = api instanceof Double d ? String.valueOf(d.longValue()) : text(api);
            String lead = group1("^(\\d+)", s.strip(), 0);
            if (apiLevel.equals(lead)) {
                return rel;
            }
        }
        return null;
    }

    static Long daysUntil(String date) {
        if (!has(date)) {
            return null;
        }
        try {
            return ChronoUnit.DAYS.between(TODAY, LocalDate.parse(date));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    // ---------- latest versions ----------

    static String mavenLatest(Artifact a) {
        String path = a.group().replace('.', '/') + "/" + a.artifact();
        String xml = get("https://repo1.maven.org/maven2/" + path + "/maven-metadata.xml");
        if (!has(xml)) {
            return null;
        }
        String latest = group1("<latest>([^<]+)</latest>", xml, 0);
        if (latest != null) {
            return latest;
        }
        String last = null;
        Matcher m = Pattern.compile("<version>([^<]+)</version>").matcher(xml);
        while (m.find()) {
            last = m.group(1);
        }
        return last;
    }

    record NpmMeta(String latest, String deprecated, String lastPublish) {}

    /**
     * Latest version, deprecation of the installed or latest version, and last publish.
     *
     * <p>npm's {@code deprecated} flag only catches packages the maintainer formally
     * deprecated. Plenty of dead packages were simply abandoned, so the last
     * publish date is the more reliable staleness signal. Only the full document carries
     * publish times — the abbreviated one's "modified" also moves on metadata-only edits.
     */
    static NpmMeta npmMeta(String pkg, Set<String> installed, boolean publishDates) {
        String url = "https://registry.npmjs.org/" + pkg.replace("/", "%2F");
        Map<String, Object> doc = obj(publishDates ? getJson(url) : getJson(url, NPM_ABBREVIATED));
        String latest = nonEmpty(obj(doc.get("dist-tags")).get("latest"));
        Map<String, Object> versions = obj(doc.get("versions"));
        List<String> check = new ArrayList<>(installed);
        if (latest != null) {
            check.add(latest);
        }
        String deprecated = null;
        for (String v : check) {
            Object flag = obj(versions.get(v)).get("deprecated");
            deprecated = Boolean.TRUE.equals(flag) ? "true" : nonEmpty(flag);
            if (deprecated != null) {
                break;
            }
        }
        String last = null;
        for (Map.Entry<String, Object> e : obj(doc.get("time")).entrySet()) {
            if (!e.getKey().equals("created") && !e.getKey().equals("modified")) {
                String t = text(e.getValue());
                if (last == null || t.compareTo(last) > 0) {
                    last = t;
                }
            }
        }
        return new NpmMeta(latest, deprecated, day(last));
    }

    // ---------- Expo ----------

    record ExpoPins(String sdk, Map<String, String> pins, String source, String newestSdk, boolean deprecated) {}

    /**
     * The versions `expo install --check` validates against: the SDK's native-modules list, overlaid with
     * the SDK's relatedPackages and its expo / react-native / react versions — remote wins, as in the CLI.
     */
    static ExpoPins expoPins(String expoVersion, Path expoDir) throws IOException {
        String sdk = major(expoVersion) + ".0.0";
        Map<String, String> pins = new LinkedHashMap<>();
        String source = "api.expo.dev";
        List<Object> remote = list(obj(getJson("https://api.expo.dev/v2/sdks/" + sdk + "/native-modules")).get("data"));
        if (!remote.isEmpty()) {
            for (Object o : remote) {
                Map<String, Object> e = obj(o);
                pins.put(text(e.get("npmPackage")), text(e.get("versionRange")));
            }
        } else if (expoDir != null && Files.exists(expoDir.resolve("bundledNativeModules.json"))) {
            obj(Json.parse(read(expoDir.resolve("bundledNativeModules.json")))).forEach((k, v) -> pins.put(k, text(v)));
            source = "installed expo " + expoVersion + " (api.expo.dev unreachable)";
        }
        Map<String, Object> sdkVersions = obj(obj(obj(getJson("https://api.expo.dev/v2/versions/latest"))
                .get("data")).get("sdkVersions"));
        Map<String, Object> mine = obj(sdkVersions.get(sdk));
        obj(mine.get("relatedPackages")).forEach((k, v) -> pins.put(k, text(v)));
        putIf(pins, "expo", nonEmpty(mine.get("expoVersion")));
        putIf(pins, "react-native", nonEmpty(mine.get("facebookReactNativeVersion")));
        putIf(pins, "react", nonEmpty(mine.get("facebookReactVersion")));
        String newest = null;
        for (Map.Entry<String, Object> e : sdkVersions.entrySet()) {
            if (Boolean.TRUE.equals(obj(e.getValue()).get("beta"))) {
                continue;
            }
            Long m = major(e.getKey());
            if (m != null && (newest == null || m > major(newest))) {
                newest = e.getKey();
            }
        }
        return new ExpoPins(sdk, pins, source, newest, Boolean.TRUE.equals(mine.get("isDeprecated")));
    }

    // ---------- semver, enough for npm and Expo ranges ----------

    static boolean satisfies(String range, String version) {
        int[] v = version == null ? null : semver(version);
        if (v == null || range == null) {
            return false;
        }
        for (String alt : range.split("\\|\\|")) {
            String a = alt.trim();
            if (a.isEmpty() || a.equals("*") || a.equalsIgnoreCase("x") || a.equals("latest")) {
                return true;
            }
            Matcher hyphen = Pattern.compile("^(\\S+)\\s+-\\s+(\\S+)$").matcher(a);
            if (hyphen.matches()) {
                if (comparator(">=" + hyphen.group(1), v) && comparator("<=" + hyphen.group(2), v)) {
                    return true;
                }
                continue;
            }
            boolean all = true;
            for (String part : a.split("\\s+")) {
                if (!comparator(part, v)) {
                    all = false;
                    break;
                }
            }
            if (all) {
                return true;
            }
        }
        return false;
    }

    /** [major, minor, patch, parts given]; prerelease tags are ignored. */
    static int[] semver(String s) {
        Matcher m = Pattern.compile("^v?(\\d+)(?:\\.(\\d+|[xX*]))?(?:\\.(\\d+|[xX*]))?").matcher(s.trim());
        if (!m.find()) {
            return null;
        }
        int[] out = new int[4];
        out[0] = Integer.parseInt(m.group(1));
        out[3] = 1;
        for (int i = 2; i <= 3; i++) {
            String g = m.group(i);
            if (g == null || !Character.isDigit(g.charAt(0))) {
                break;
            }
            out[i - 1] = Integer.parseInt(g);
            out[3] = i;
        }
        return out;
    }

    static boolean comparator(String c, int[] v) {
        String op = or(group1("^(>=|<=|>|<|=|\\^|~)", c, 0), "");
        int[] b = semver(c.substring(op.length()));
        if (b == null) {
            return false;
        }
        int cmp = compare(v, b);
        int parts = b[3];
        return switch (op) {
            case ">=" -> cmp >= 0;
            case ">" -> cmp > 0;
            case "<=" -> cmp <= 0;
            case "<" -> cmp < 0;
            case "^" -> cmp >= 0 && (b[0] > 0 || parts == 1 ? v[0] == b[0]
                    : b[1] > 0 || parts == 2 ? v[0] == 0 && v[1] == b[1]
                    : v[0] == 0 && v[1] == 0 && v[2] == b[2]);
            case "~" -> cmp >= 0 && v[0] == b[0] && (parts == 1 || v[1] == b[1]);
            default -> v[0] == b[0] && (parts < 2 || v[1] == b[1]) && (parts < 3 || v[2] == b[2]);
        };
    }

    static int compare(int[] a, int[] b) {
        for (int i = 0; i < 3; i++) {
            if (a[i] != b[i]) {
                return Integer.compare(a[i], b[i]);
            }
        }
        return 0;
    }

    static int compareVersions(String a, String b) {
        int[] x = semver(a);
        int[] y = semver(b);
        return x == null || y == null ? a.compareTo(b) : compare(x, y);
    }

    // ---------- risk ----------

    static Long major(String v) {
        Matcher m = Pattern.compile("v?(\\d+)").matcher(v == null ? "" : v);
        return m.lookingAt() ? Long.valueOf(m.group(1)) : null;
    }

    /** Tier: EOL | STALE | RISK | PINNED | DRIFT | OK. */
    record Verdict(String tier, String note) {}

    static Verdict classify(String cur, String latest, String eolDate, boolean isEol, String deprecated,
                            String lastPublish) {
        if (has(deprecated)) {
            return new Verdict("EOL", "deprecated by maintainer: "
                    + deprecated.substring(0, Math.min(70, deprecated.length())));
        }
        if (isEol) {
            return new Verdict("EOL", "past end of support" + (has(eolDate) ? " (" + eolDate + ")" : ""));
        }
        Long d = daysUntil(eolDate);
        if (d != null && d < 0) {
            return new Verdict("EOL", "support ended " + eolDate);
        }
        if (d != null && d <= 180) {
            return new Verdict("RISK", fmt("support ends %s (%d days)", eolDate, d));
        }
        Long mc = major(cur);
        Long ml = major(latest);
        if (mc != null && ml != null && ml > mc) {
            long behind = ml - mc;
            return new Verdict("RISK", fmt("%d major version%s behind (latest %s)",
                    behind, behind > 1 ? "s" : "", latest));
        }
        if (has(lastPublish)) {
            Long age = daysUntil(lastPublish);
            if (age != null && age < -730) {
                return new Verdict("STALE", fmt("no release since %s (%.1f years) — check if abandoned",
                        lastPublish, -age / 365.0));
            }
        }
        // a major-only pin (java 21, node 24) tracks its cycle; patch drift is not drift
        if (has(cur) && !cur.contains(".") && has(eolDate)) {
            return new Verdict("OK", "supported until " + eolDate);
        }
        if (has(latest) && has(cur) && !latest.equals(stripRange(cur))) {
            return new Verdict("DRIFT", "latest " + latest);
        }
        return new Verdict("OK", has(eolDate) ? "supported until " + eolDate : "current");
    }

    /**
     * Behind latest on purpose: held by the root `overrides`, an exact mirror of a range another direct
     * dependency declares (a hoisting mirror), or inside such a range that excludes latest.
     */
    static Verdict pinned(List<String> declared, String installed, String latest, List<Holder> holders,
                          String override) {
        if (!has(latest) || !has(installed) || latest.equals(installed)) {
            return null;
        }
        if (has(override) && satisfies(override, installed) && !satisfies(override, latest)) {
            return new Verdict("PINNED", fmt("held by the root overrides at %s (latest %s)", override, latest));
        }
        for (Holder h : holders) {
            if (declared.contains(h.range())) {
                return new Verdict("PINNED", fmt("mirrors %s %s (latest %s)", h.parent(), h.range(), latest));
            }
        }
        for (Holder h : holders) {
            if (satisfies(h.range(), installed) && !satisfies(h.range(), latest)) {
                return new Verdict("PINNED", fmt("held by %s %s (latest %s)", h.parent(), h.range(), latest));
            }
        }
        return null;
    }

    static final List<String> TIER_ORDER = List.of("EOL", "STALE", "RISK", "DRIFT", "PINNED", "OK", "?");

    static int rank(String tier) {
        int i = TIER_ORDER.indexOf(tier);
        return i < 0 ? 9 : i;
    }

    // ---------- main ----------

    record PlatformEntry(String slug, String label, String version) {}

    record Finding(String tier, String name, String version, String note) {}

    record Row(Verdict verdict, String name, String installed, String latest, String where) {}

    record Doc(String file, String text) {}

    public static void main(String[] args) throws Exception {
        Pom pom = readPom();
        List<Module> modules = discoverModules();
        Map<String, SortedSet<String>> images = readImages();

        Set<String> workspacePackages = new LinkedHashSet<>();
        for (Module m : modules) {
            if (has(m.pkgName())) {
                workspacePackages.add(m.pkgName());
            }
        }
        Map<String, List<Module>> declaredBy = new TreeMap<>();
        for (Module m : modules) {
            for (String pkg : m.all()) {
                if (!workspacePackages.contains(pkg)) {
                    declaredBy.computeIfAbsent(pkg, k -> new ArrayList<>()).add(m);
                }
            }
        }
        Map<String, String> anyInstalled = new HashMap<>();
        declaredBy.forEach((pkg, ms) -> {
            for (Module m : ms) {
                String v = installedVersion(m, pkg);
                if (v != null) {
                    anyInstalled.putIfAbsent(pkg, v);
                }
            }
        });

        System.out.println("PAYMENT GATEWAY DEPENDENCY + SUPPORT SCAN");
        System.out.println("scanned " + TODAY + "   (versions from repo, support dates from endoflife.date)");
        System.out.println();

        // platform ---------------------------------------------------------
        List<String> slugs = new ArrayList<>(EOL_PRODUCTS.keySet());
        List<List<Object>> releases = parallelMap(slugs, 8, Scan::eolFor);
        Map<String, List<Object>> eolCache = new HashMap<>();
        for (int i = 0; i < slugs.size(); i++) {
            eolCache.put(slugs.get(i), releases.get(i));
        }

        System.out.println("== PLATFORM ==");
        printf("%-20s %-12s %-12s %-12s %-6s %s%n", "component", "in repo", "latest", "eol", "lts", "status");

        List<PlatformEntry> platform = new ArrayList<>();
        if (pom.java() != null) {
            platform.add(new PlatformEntry("eclipse-temurin", "Java", pom.java()));
        }
        if (pom.springBoot() != null) {
            platform.add(new PlatformEntry("spring-boot", "Spring Boot", pom.springBoot()));
        }
        for (Map.Entry<String, SortedSet<String>> img : images.entrySet()) {
            String base = img.getKey().substring(img.getKey().lastIndexOf('/') + 1);
            if (base.equals("eclipse-temurin")) {
                continue;
            }
            String slug = IMAGE_SLUGS.get(base);
            if (slug != null) {
                String label = base;
                if ("postgres".equals(base)) {
                    label = "PostgreSQL";
                } else if ("kafka".equals(base)) {
                    label = "Apache Kafka";
                } else if ("node".equals(base)) {
                    label = "Node.js";
                } else if ("redis".equals(base)) {
                    label = "Redis";
                }
                platform.add(new PlatformEntry(slug, label, img.getValue().first().replaceFirst("-.*$", "")));
            }
        }
        if (anyInstalled.containsKey("react")) {
            platform.add(new PlatformEntry("react", "React", anyInstalled.get("react")));
        }
        if (anyInstalled.containsKey("react-native")) {
            platform.add(new PlatformEntry("react-native", "React Native", anyInstalled.get("react-native")));
        }

        List<Finding> findings = new ArrayList<>();
        for (PlatformEntry entry : platform) {
            Map<String, Object> cyc = matchCycle(eolCache.get(entry.slug()), entry.version());
            String eol = null;
            String latest = null;
            String lts = "";
            Verdict verdict;
            if (cyc != null) {
                eol = nonEmpty(cyc.get("eolFrom"));
                latest = nonEmpty(obj(cyc.get("latest")).get("name"));
                lts = Boolean.TRUE.equals(cyc.get("isLts")) ? "yes" : "";
                verdict = classify(entry.version(), latest, eol, Boolean.TRUE.equals(cyc.get("isEol")), null, null);
            } else {
                verdict = new Verdict("?", startsWithDigit(entry.version())
                        ? "no support data for this cycle" : "tag pins no version");
            }
            printf("%-20s %-12s %-12s %-12s %-6s %s [%s]%n", entry.label(), entry.version(),
                    or(latest, "-"), or(eol, "-"), lts, verdict.note(), verdict.tier());
            if (verdict.tier().equals("EOL") || verdict.tier().equals("RISK")) {
                findings.add(new Finding(verdict.tier(), entry.label(), entry.version(), verdict.note()));
            }
        }

        // backend libs -----------------------------------------------------
        System.out.println();
        System.out.println("== BACKEND LIBRARIES (explicitly pinned in pom.xml) ==");
        printf("%-42s %-14s %-14s %s%n", "artifact", "in repo", "latest", "status");
        List<Artifact> pinnedArtifacts = pom.pinned().stream()
                .filter(a -> !a.artifact().equals("Liftsync-backend") && !a.artifact().equals("backend")
                        && !a.artifact().equals("payment-gateway"))
                .toList();
        List<String> latestPinned = parallelMap(pinnedArtifacts, 8, Scan::mavenLatest);
        for (int i = 0; i < pinnedArtifacts.size(); i++) {
            Artifact a = pinnedArtifacts.get(i);
            String latest = latestPinned.get(i);
            Verdict verdict = classify(a.version(), latest, null, false, null, null);
            String group = a.group().substring(a.group().lastIndexOf('.') + 1);
            printf("%-42s %-14s %-14s %s [%s]%n", group + ":" + a.artifact(), a.version(),
                    or(latest, "?"), verdict.note(), verdict.tier());
            if (verdict.tier().equals("EOL") || verdict.tier().equals("RISK")) {
                findings.add(new Finding(verdict.tier(), a.group() + ":" + a.artifact(), a.version(), verdict.note()));
            }
        }

        // Expo pins, if any module is an Expo app --------------------------
        Module expoModule = modules.stream().filter(m -> m.declares("expo") && !m.dir().equals(ROOT)).findFirst()
                .orElse(modules.stream().filter(m -> m.declares("expo")).findFirst().orElse(null));
        String expoVersion = expoModule == null ? null : installedVersion(expoModule, "expo");
        ExpoPins expo = expoVersion == null ? null : expoPins(expoVersion, installedDir(expoModule, "expo"));

        // npm --------------------------------------------------------------
        System.out.println();
        System.out.println("== NPM (" + String.join(", ", modules.stream()
                .map(m -> m.name() + "=" + (m.dir().equals(ROOT) ? "." : ROOT.relativize(m.dir()).toString()))
                .toList()) + ") ==");
        if (expo != null) {
            System.out.println("Expo-owned packages judged against Expo SDK " + major(expo.sdk()) + " pins from "
                    + expo.source() + ", the same check as `expo install --check`");
        }
        List<String> packages = new ArrayList<>(declaredBy.keySet());
        Map<String, Set<String>> installedByPkg = new HashMap<>();
        for (String pkg : packages) {
            Set<String> vs = new TreeSet<>(Scan::compareVersions);
            for (Module m : declaredBy.get(pkg)) {
                String v = installedVersion(m, pkg);
                if (v != null) {
                    vs.add(v);
                }
            }
            installedByPkg.put(pkg, vs);
        }
        Set<String> expoOwnedPkgs = new LinkedHashSet<>();
        for (String pkg : packages) {
            if (expo != null && expo.pins().containsKey(pkg) && declaredBy.get(pkg).stream().anyMatch(m -> m.declares("expo"))) {
                expoOwnedPkgs.add(pkg);
            }
        }
        List<NpmMeta> metas = parallelMap(packages, 12,
                pkg -> npmMeta(pkg, installedByPkg.get(pkg), !expoOwnedPkgs.contains(pkg)));
        Map<String, List<Holder>> holders = holders(modules, declaredBy.keySet(), workspacePackages);
        Map<String, String> overrides = new HashMap<>();
        if (Files.exists(ROOT.resolve("package.json"))) {
            obj(obj(Json.parse(read(ROOT.resolve("package.json")))).get("overrides"))
                    .forEach((k, v) -> putIf(overrides, k, nonEmpty(v)));
        }
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < packages.size(); i++) {
            String pkg = packages.get(i);
            NpmMeta meta = metas.get(i);
            List<Module> ms = declaredBy.get(pkg);
            Set<String> installed = installedByPkg.get(pkg);
            String lowest = installed.isEmpty() ? null : installed.iterator().next();
            String where = String.join(",", ms.stream().map(Module::name).toList());
            boolean expoOwned = expoOwnedPkgs.contains(pkg);
            Long age = daysUntil(meta.lastPublish());
            Verdict verdict;
            if (installed.isEmpty()) {
                verdict = new Verdict("?", "declared but not installed — run npm install");
            } else if (has(meta.deprecated())) {
                verdict = classify(lowest, meta.latest(), null, false, meta.deprecated(), null);
            } else if (expoOwned) {
                String pin = expo.pins().get(pkg);
                boolean ok = installed.stream().allMatch(v -> satisfies(pin, v));
                verdict = ok ? new Verdict("OK", "matches Expo SDK " + major(expo.sdk()) + " pin " + pin)
                        : new Verdict("RISK", "off Expo SDK " + major(expo.sdk()) + " pin " + pin);
            } else if (age != null && age < -730) {
                // abandonment outranks a version lag, and a stale mirror is still stale
                verdict = new Verdict("STALE", fmt("no release since %s (%.1f years) — check if abandoned",
                        meta.lastPublish(), -age / 365.0));
            } else {
                List<String> declared = ms.stream().map(m -> m.range(pkg)).toList();
                Verdict held = pinned(declared, lowest, meta.latest(), holders.getOrDefault(pkg, List.of()),
                        overrides.get(pkg));
                verdict = held != null ? held : classify(lowest, meta.latest(), null, false, null, null);
            }
            rows.add(new Row(verdict, pkg, installed.isEmpty() ? "-" : String.join("/", installed), meta.latest(), where));
        }
        rows.sort(Comparator.comparingInt((Row r) -> rank(r.verdict().tier())).thenComparing(Row::name));
        printf("%-44s %-12s %-12s %-26s %s%n", "package", "installed", "latest", "where", "status");
        for (Row row : rows) {
            Verdict verdict = row.verdict();
            printf("%-44s %-12s %-12s %-26s %s [%s]%n", row.name(), row.installed(), or(row.latest(), "?"),
                    row.where(), verdict.note(), verdict.tier());
            if (List.of("EOL", "RISK", "STALE").contains(verdict.tier())) {
                findings.add(new Finding(verdict.tier(), row.name() + " (" + row.where() + ")", row.installed(),
                        verdict.note()));
            }
        }

        // native -----------------------------------------------------------
        // root is excluded: it declares expo / react-native only so hoisting keeps one copy
        for (Module m : modules) {
            if (m.dir().equals(ROOT) || !m.declares("react-native")) {
                continue;
            }
            nativeBlock(m, expo, eolCache, findings);
        }

        // instructions cross-check ----------------------------------------
        System.out.println();
        System.out.println("== INSTRUCTIONS vs REALITY ==");
        List<Doc> claimed = new ArrayList<>();
        List<Path> docPaths = new ArrayList<>(List.of(
                ROOT.resolve("AGENTS.md"),
                ROOT.resolve("CLAUDE.md"),
                ROOT.resolve(".claude/CLAUDE.md")));
        Path rules = ROOT.resolve(".claude/rules");
        if (Files.isDirectory(rules)) {
            try (Stream<Path> s = Files.list(rules)) {
                docPaths.addAll(s.filter(p -> p.toString().endsWith(".md")).sorted().toList());
            }
        }
        for (Path fp : docPaths) {
            if (Files.exists(fp)) {
                claimed.add(new Doc(ROOT.relativize(fp).toString(), read(fp)));
            }
        }
        Map<String, String> actual = new HashMap<>(anyInstalled);
        putIf(actual, "spring-boot", pom.springBoot());
        putIf(actual, "java", pom.java());
        for (Map.Entry<String, SortedSet<String>> img : images.entrySet()) {
            String base = img.getKey().substring(img.getKey().lastIndexOf('/') + 1);
            String tag = img.getValue().first().replaceFirst("-.*$", "");
            actual.putIfAbsent("image:" + base, tag);
            if (IMAGE_SLUGS.containsKey(base)) {
                actual.putIfAbsent("image:" + IMAGE_SLUGS.get(base), tag);
            }
        }
        findings.addAll(versionClaims(claimed, actual));

        // any library named in the instructions that is not an actual dependency
        List<String> suspects = List.of("tailwindcss", "tailwind", "redux", "zustand", "lombok", "stomp", "typescript");
        for (String name : suspects) {
            Pattern word = Pattern.compile("\\b" + Pattern.quote(name) + "\\b", Pattern.CASE_INSENSITIVE);
            List<String> mentioned = claimed.stream()
                    .filter(doc -> word.matcher(doc.text()).find())
                    .map(Doc::file)
                    .toList();
            boolean installed = name.equals("tailwind")
                    ? declaredBy.containsKey("tailwindcss")
                    : declaredBy.keySet().stream().anyMatch(dep -> dep.toLowerCase(Locale.ROOT).contains(name));
            if (mentioned.isEmpty() || installed || !name.startsWith("tailwind")) {
                continue;
            }
            // an explicit "there is no X" is correct documentation, not a mismatch
            Pattern negation = Pattern.compile("(no|not|without)[\\s`*_'\"]+" + Pattern.quote(name),
                    Pattern.CASE_INSENSITIVE);
            List<String> negated = claimed.stream()
                    .filter(doc -> negation.matcher(doc.text()).find())
                    .map(Doc::file)
                    .toList();
            if (!negated.isEmpty()) {
                System.out.println("  ok: absence of '" + name + "' is documented in " + String.join(", ", negated));
                continue;
            }
            System.out.println("  MISMATCH: '" + name + "' described in " + String.join(", ", mentioned)
                    + " but not in any package.json");
            findings.add(new Finding("RISK", name, "-", "named in instructions, not installed"));
        }

        // summary ----------------------------------------------------------
        System.out.println();
        System.out.println("== NEEDS ATTENTION ==");
        if (findings.isEmpty()) {
            System.out.println("  nothing past support, a major behind, off an Expo pin, or contradicting the instructions.");
        }
        findings.sort(Comparator.comparingInt(f -> rank(f.tier())));
        for (Finding f : findings) {
            printf("  [%-5s] %-50s %-12s %s%n", f.tier(), f.name(), f.version(), f.note());
        }
    }

    // ---------- native toolchain ----------

    static void nativeBlock(Module m, ExpoPins expo, Map<String, List<Object>> eol, List<Finding> findings)
            throws IOException {
        String rn = installedVersion(m, "react-native");
        Path rnDir = installedDir(m, "react-native");
        String rel = ROOT.relativize(m.dir()).toString();
        System.out.println();
        System.out.println("== NATIVE: " + m.name() + " (" + rel + ") ==");

        String expoVersion = installedVersion(m, "expo");
        if (expo != null && expoVersion != null) {
            Long mine = major(expoVersion);
            Long newest = major(expo.newestSdk());
            Verdict v = expo.deprecated() ? new Verdict("EOL", "Expo has deprecated SDK " + mine)
                    : newest != null && newest > mine ? new Verdict("RISK", fmt("%d SDK%s behind (newest stable %d)",
                    newest - mine, newest - mine > 1 ? "s" : "", newest))
                    : new Verdict("OK", "newest stable SDK");
            printf("%-22s %-12s %s [%s]%n", "Expo SDK", expoVersion, v.note(), v.tier());
            if (!v.tier().equals("OK")) {
                findings.add(new Finding(v.tier(), "Expo SDK (" + m.name() + ")", expoVersion, v.note()));
            }
        }

        Map<String, Object> props = buildProperties(m.dir());
        Map<String, Object> androidProps = obj(props.get("android"));
        Map<String, Object> iosProps = obj(props.get("ios"));

        String toml = rnDir == null ? "" : readIfExists(rnDir.resolve("gradle/libs.versions.toml"));
        String catalog = "react-native " + rn + " catalog";
        System.out.println("android (" + (has(toml) ? catalog : "no react-native version catalog found")
                + (androidProps.isEmpty() ? "" : ", overridden by expo-build-properties") + ")");
        for (String[] sdk : List.of(new String[]{"compileSdk", "compileSdkVersion"},
                new String[]{"targetSdk", "targetSdkVersion"}, new String[]{"minSdk", "minSdkVersion"})) {
            String override = numText(androidProps.get(sdk[1]));
            String api = or(override, tomlValue(toml, sdk[0]));
            if (!has(api)) {
                continue;
            }
            Map<String, Object> cyc = androidCycle(eol.get("android"), api);
            String os = cyc == null ? "?" : "Android " + text(cyc.get("name"));
            if (sdk[0].equals("minSdk")) {
                printf("  %-20s %-12s %s — the oldest OS supported; being EOL is the point, not a finding%n",
                        sdk[0], api, os);
                continue;
            }
            Verdict v = cyc == null ? new Verdict("?", "no support data")
                    : classify(null, null, nonEmpty(cyc.get("eolFrom")), Boolean.TRUE.equals(cyc.get("isEol")), null, null);
            String note = v.tier().equals("OK") ? os + " supported" : os + " " + v.note();
            printf("  %-20s %-12s %s [%s]%n", sdk[0], api, note, v.tier());
            if (v.tier().equals("EOL") || v.tier().equals("RISK")) {
                findings.add(new Finding(v.tier(), "Android " + sdk[0] + " (" + m.name() + ")", api, note));
            }
        }
        String kotlin = or(numText(androidProps.get("kotlinVersion")), tomlValue(toml, "kotlin"));
        if (has(kotlin)) {
            Map<String, Object> cyc = matchCycle(eol.get("kotlin"), kotlin);
            String status = cyc == null ? "no support data"
                    : Boolean.TRUE.equals(cyc.get("isEol")) ? "cycle " + text(cyc.get("name")) + " EOL "
                    + or(nonEmpty(cyc.get("eolFrom")), "") : "cycle " + text(cyc.get("name")) + " supported";
            printf("  %-20s %-12s %s — set by react-native, moves only with a react-native bump%n", "Kotlin", kotlin,
                    status);
        }
        String agp = tomlValue(toml, "agp");
        String buildTools = or(numText(androidProps.get("buildToolsVersion")), tomlValue(toml, "buildTools"));
        if (has(agp) || has(buildTools)) {
            printf("  %-20s %s / %s%n", "AGP / build tools", or(agp, "?"), or(buildTools, "?"));
        }
        Path wrapper = m.dir().resolve("android/gradle/wrapper/gradle-wrapper.properties");
        if (Files.exists(wrapper)) {
            String gradle = group1("gradle-([\\d.]+)-(?:bin|all)\\.zip", read(wrapper), 0);
            Map<String, Object> cyc = matchCycle(eol.get("gradle"), gradle);
            printf("  %-20s %-12s %s%n", "Gradle wrapper", or(gradle, "?"), cyc == null ? "no support data"
                    : Boolean.TRUE.equals(cyc.get("isEol")) ? "cycle " + text(cyc.get("name")) + " EOL" : "supported");
        } else {
            printf("  %-20s %s%n", "Gradle wrapper", "android/ not generated — comes from prebuild");
        }

        System.out.println("ios");
        Path ios = m.dir().resolve("ios");
        String target = numText(iosProps.get("deploymentTarget"));
        String source = "expo-build-properties";
        if (!has(target) && Files.exists(ios.resolve("Podfile.properties.json"))) {
            target = nonEmpty(obj(Json.parse(read(ios.resolve("Podfile.properties.json")))).get("ios.deploymentTarget"));
            source = "Podfile.properties.json";
        }
        if (!has(target) && Files.exists(ios.resolve("Podfile"))) {
            target = group1("platform :ios,[^\\n]*?'([\\d.]+)'", read(ios.resolve("Podfile")), 0);
            source = "Podfile default";
        }
        if (has(target)) {
            Map<String, Object> cyc = matchCycle(eol.get("ios"), target);
            String os = cyc == null ? "no support data" : "iOS " + text(cyc.get("name"))
                    + (Boolean.TRUE.equals(cyc.get("isEol")) ? " EOL" : " maintained");
            printf("  %-20s %-12s %s (%s) — the oldest OS supported, context not a finding%n", "deployment target",
                    target, os, source);
        } else {
            printf("  %-20s %s%n", "deployment target", "ios/ not generated and no expo-build-properties override");
        }
        Path lock = ios.resolve("Podfile.lock");
        if (Files.exists(lock)) {
            String lockText = read(lock);
            String cocoapods = group1("(?m)^COCOAPODS: (.+)$", lockText, 0);
            String reactCore = group1("(?m)^  - React-Core \\(([^)]+)\\)", lockText, 0);
            String note = has(reactCore) && has(rn) && !reactCore.equals(rn)
                    ? "React-Core " + reactCore + " but react-native " + rn
                    + " installed — ios/ predates the upgrade, run `npx expo prebuild --clean` before a local build"
                    : "React-Core " + or(reactCore, "?") + " matches react-native";
            printf("  %-20s CocoaPods %s; %s%n", "Podfile.lock", or(cocoapods, "?"), note);
        } else {
            printf("  %-20s %s%n", "Podfile.lock", "ios/ not generated — comes from prebuild");
        }
    }

    static Map<String, Object> buildProperties(Path moduleDir) throws IOException {
        Path app = moduleDir.resolve("app.json");
        if (!Files.exists(app)) {
            return Map.of();
        }
        for (Object p : list(obj(obj(Json.parse(read(app))).get("expo")).get("plugins"))) {
            List<Object> entry = list(p);
            if (entry.size() > 1 && "expo-build-properties".equals(text(entry.get(0)))) {
                return obj(entry.get(1));
            }
        }
        return Map.of();
    }

    static String tomlValue(String toml, String key) {
        return has(toml) ? group1("(?m)^" + Pattern.quote(key) + "\\s*=\\s*\"([^\"]+)\"", toml, 0) : null;
    }

    // ---------- version claims in the instructions ----------

    record Claim(String label, String key) {}

    static final List<Claim> CLAIMS = List.of(
            new Claim("Expo SDK", "expo"),
            new Claim("React Native", "react-native"),
            new Claim("React(?! Native)", "react"),
            new Claim("TypeScript", "typescript"),
            new Claim("Vite", "vite"),
            new Claim("Spring Boot", "spring-boot"),
            new Claim("Java", "java"),
            new Claim("PostgreSQL", "image:postgres"),
            new Claim("Postgres", "image:postgres"),
            new Claim("Redis", "image:redis"),
            new Claim("Kafka", "image:kafka"),
            new Claim("Apache Kafka", "image:kafka"),
            new Claim("MySQL", "image:mysql"),
            new Claim("RabbitMQ", "image:rabbitmq"));

    /**
     * Only bold text counts as a version claim — "**React 19.3.0**" or "Expo SDK **58.0.25**".
     * Prose like "stay off TypeScript 7" names a version without claiming it is installed.
     */
    static List<Finding> versionClaims(List<Doc> docs, Map<String, String> actual) {
        List<Finding> out = new ArrayList<>();
        int checked = 0;
        Pattern bold = Pattern.compile("\\*\\*([^*\\n]+)\\*\\*");
        for (Doc doc : docs) {
            for (Claim c : CLAIMS) {
                String installed = actual.get(c.key());
                if (!has(installed)) {
                    continue;
                }
                String label = "(?<![\\w-])" + c.label();
                List<int[]> hits = new ArrayList<>();
                List<String> versions = new ArrayList<>();
                Matcher outside = Pattern.compile(label + "\\s*\\*\\*\\s*[~^]?(\\d+(?:\\.\\d+)*)").matcher(doc.text());
                while (outside.find()) {
                    hits.add(new int[]{outside.start()});
                    versions.add(outside.group(1));
                }
                Matcher span = bold.matcher(doc.text());
                Pattern inside = Pattern.compile(label + "\\s+[~^]?(\\d+(?:\\.\\d+)*)");
                while (span.find()) {
                    Matcher in = inside.matcher(span.group(1));
                    while (in.find()) {
                        hits.add(new int[]{span.start(1) + in.start()});
                        versions.add(in.group(1));
                    }
                }
                for (int i = 0; i < versions.size(); i++) {
                    String claim = versions.get(i);
                    checked++;
                    if (installed.equals(claim) || installed.startsWith(claim + ".")) {
                        continue;
                    }
                    int line = doc.text().substring(0, hits.get(i)[0]).split("\n", -1).length;
                    String name = c.label().replace("(?! Native)", "");
                    System.out.println("  DRIFT: " + doc.file() + ":" + line + " says " + name + " " + claim
                            + ", the repo has " + installed);
                    out.add(new Finding("DRIFT", doc.file() + ":" + line, claim,
                            name + " is " + installed + " — fix the instruction or the dependency"));
                }
            }
        }
        if (out.isEmpty()) {
            System.out.println("  ok: all " + checked + " version claims in bold match the repo");
        }
        return out;
    }

    // ---------- helpers ----------

    static <T, R> List<R> parallelMap(List<T> items, int workers, Function<T, R> fn) throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(workers)) {
            List<Future<R>> futures = new ArrayList<>();
            for (T item : items) {
                futures.add(pool.submit(() -> fn.apply(item)));
            }
            List<R> out = new ArrayList<>();
            for (Future<R> f : futures) {
                out.add(f.get());
            }
            return out;
        }
    }

    /** Locale.ROOT, or a Spanish default locale prints "2,5 years". */
    static String fmt(String format, Object... args) {
        return String.format(Locale.ROOT, format, args);
    }

    static void printf(String format, Object... args) {
        System.out.print(fmt(format, args));
    }

    static String read(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    static String readIfExists(Path p) throws IOException {
        return Files.exists(p) ? read(p) : "";
    }

    static String group1(String regex, String text, int flags) {
        Matcher m = Pattern.compile(regex, flags).matcher(text);
        return m.find() ? m.group(1) : null;
    }

    static boolean has(String s) {
        return s != null && !s.isEmpty();
    }

    static String or(String s, String fallback) {
        return has(s) ? s : fallback;
    }

    static void putIf(Map<String, String> map, String key, String value) {
        if (has(value)) {
            map.put(key, value);
        }
    }

    static boolean startsWithDigit(String s) {
        return has(s) && Character.isDigit(s.charAt(0));
    }

    static String stripRange(String spec) {
        return spec.replaceFirst("^[\\^~]+", "");
    }

    static String day(String iso) {
        return iso == null ? null : iso.substring(0, Math.min(10, iso.length()));
    }

    static String text(Object o) {
        return o instanceof String s ? s : "";
    }

    /** app.json numbers parse as Double; 35.0 means API 35. */
    static String numText(Object o) {
        if (o instanceof Double d) {
            return d == Math.floor(d) ? String.valueOf(d.longValue()) : String.valueOf(d);
        }
        return nonEmpty(o);
    }

    static String nonEmpty(Object o) {
        return o instanceof String s && !s.isEmpty() ? s : null;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> obj(Object o) {
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    @SuppressWarnings("unchecked")
    static List<Object> list(Object o) {
        return o instanceof List<?> l ? (List<Object>) l : List.of();
    }

    /** Just enough JSON for the registry and endoflife.date responses — the JDK ships no parser. */
    static final class Json {
        private final String s;
        private int i;

        private Json(String s) {
            this.s = s;
        }

        static Object parse(String text) {
            Json p = new Json(text);
            Object v = p.value();
            p.skipWhitespace();
            if (p.i != p.s.length()) {
                throw p.error("trailing content");
            }
            return v;
        }

        private Object value() {
            skipWhitespace();
            if (i >= s.length()) {
                throw error("unexpected end");
            }
            return switch (s.charAt(i)) {
                case '{' -> object();
                case '[' -> array();
                case '"' -> string();
                case 't' -> literal("true", Boolean.TRUE);
                case 'f' -> literal("false", Boolean.FALSE);
                case 'n' -> literal("null", null);
                default -> number();
            };
        }

        private Map<String, Object> object() {
            Map<String, Object> out = new LinkedHashMap<>();
            expect('{');
            skipWhitespace();
            if (consume('}')) {
                return out;
            }
            do {
                skipWhitespace();
                String key = string();
                skipWhitespace();
                expect(':');
                out.put(key, value());
                skipWhitespace();
            } while (consume(','));
            expect('}');
            return out;
        }

        private List<Object> array() {
            List<Object> out = new ArrayList<>();
            expect('[');
            skipWhitespace();
            if (consume(']')) {
                return out;
            }
            do {
                out.add(value());
                skipWhitespace();
            } while (consume(','));
            expect(']');
            return out;
        }

        private String string() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (true) {
                if (i >= s.length()) {
                    throw error("unterminated string");
                }
                char c = s.charAt(i++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c != '\\') {
                    sb.append(c);
                    continue;
                }
                if (i >= s.length()) {
                    throw error("unterminated escape");
                }
                char e = s.charAt(i++);
                switch (e) {
                    case '"', '\\', '/' -> sb.append(e);
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'u' -> {
                        if (i + 4 > s.length()) {
                            throw error("truncated unicode escape");
                        }
                        sb.append((char) Integer.parseInt(s, i, i + 4, 16));
                        i += 4;
                    }
                    default -> throw error("bad escape");
                }
            }
        }

        private Double number() {
            int start = i;
            while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) {
                i++;
            }
            if (start == i) {
                throw error("unexpected character");
            }
            return Double.valueOf(s.substring(start, i));
        }

        private Object literal(String word, Object v) {
            if (!s.startsWith(word, i)) {
                throw error("unexpected character");
            }
            i += word.length();
            return v;
        }

        private void skipWhitespace() {
            while (i < s.length() && " \t\n\r".indexOf(s.charAt(i)) >= 0) {
                i++;
            }
        }

        private boolean consume(char c) {
            if (i < s.length() && s.charAt(i) == c) {
                i++;
                return true;
            }
            return false;
        }

        private void expect(char c) {
            if (!consume(c)) {
                throw error("expected '" + c + "'");
            }
        }

        private IllegalArgumentException error(String what) {
            return new IllegalArgumentException(what + " at offset " + i);
        }
    }
}
