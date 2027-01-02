import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.spi.ToolProvider;

/** Offline build. Compile each source set against only its declared dependencies. */
public class Build {
    private static final String SEP = File.pathSeparator;
    private static final List<String> MODULES = List.of("api", "runtime", "mechanics", "optics");

    private static void tool(String name, List<String> args) {
        int status = ToolProvider.findFirst(name).orElseThrow().run(System.out, System.err, args.toArray(String[]::new));
        if (status != 0) throw new IllegalStateException(name + " failed: " + status);
    }

    private static void compile(String source, Path output, String classpath) throws IOException {
        var args = new ArrayList<>(List.of("--release", "17", "-encoding", "UTF-8", "-proc:none",
                "-Xlint:all", "-Werror", "-classpath", classpath, "-d", output.toString()));
        try (var paths = Files.walk(Path.of(source))) {
            paths.filter(p -> p.toString().endsWith(".java")).map(Path::toString).sorted().forEach(args::add);
        }
        tool("javac", args);
    }

    private static void run(String cp, String entry, String... args) throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        var command = new ArrayList<>(List.of(java, "-Xms256m", "-Xmx1g", "-cp", cp, entry));
        command.addAll(List.of(args));
        int status = new ProcessBuilder(command).inheritIO().start().waitFor();
        if (status != 0) throw new IllegalStateException(entry + " failed: " + status);
    }

    public static void main(String[] args) throws Exception {
        String task = args.length == 0 ? "test" : args[0];
        if (!List.of("build", "test", "replay", "bench", "all", "mechanics", "optics", "core-check").contains(task))
            throw new IllegalArgumentException("Unknown build task: " + task);
        boolean single = MODULES.contains(task);
        Path temp = Files.createTempDirectory(Files.createDirectories(Path.of("build")), "engine-");
        try {
            Path base = Files.createDirectory(temp.resolve("api"));
            if (task.equals("core-check")) {
                // Exercise replacement Core with the previously built binary consumers, not the merged jar.
                compile("engine/api/src/main/java", base, base.toString());
                Path runtime = temp.resolve("runtime");
                compile("engine/runtime/src/main/java", runtime, base.toString());
                String cp = base + SEP + runtime;
                for (String name : List.of("mechanics", "optics", "precision")) {
                    Path jar = Path.of("build/principia-" + name + ".jar");
                    if (!Files.isRegularFile(jar)) throw new IOException("Build baseline jars first: " + jar);
                    cp += SEP + jar;
                }
                Path tests = temp.resolve("integration-tests");
                compile("tests/integration/src/test/java", tests, cp);
                run(cp + SEP + tests, "industry.integration.SchedulerRegression");
                return;
            }
            var bundle = new ArrayList<>(List.of("--create", "--file", "build/principia-core.jar"));
            for (String module : MODULES) {
                boolean foundation = module.equals("api") || module.equals("runtime");
                if (single && !foundation && !module.equals(task)) continue;
                String src = "engine/" + module + "/src/";
                Path classes = temp.resolve(module);
                compile(src + "main/java", classes, base.toString());
                var files = List.of("-C", classes.toString(), ".");
                bundle.addAll(files);
                var jar = new ArrayList<>(List.of("--create", "--file", "build/principia-" + module + ".jar"));
                jar.addAll(files);
                tool("jar", jar);
                if (foundation || task.equals("build")) continue;
                String cp = base + SEP + classes;
                Path tests = temp.resolve(module + "-tests");
                compile(src + "test/java", tests, cp);
                cp += SEP + tests;
                boolean check = task.equals("test") || task.equals("all") || single;
                if (module.equals("mechanics")) {
                    if (check) run(cp, "industry.core.Regression");
                    if (task.equals("replay") || task.equals("all")) run(cp, "industry.core.Replay");
                    if (task.equals("bench") || task.equals("all")) run(cp, "industry.core.Benchmark");
                } else if (check) run(cp, "industry.optics.OpticalRegression");
            }
            tool("jar", List.of("--create", "--file", "build/principia-foundation.jar",
                    "-C", base.toString(), ".", "-C", temp.resolve("runtime").toString(), "."));
            if (!single) {
                tool("jar", bundle);
                Path precision = temp.resolve("precision");
                compile("integrations/precision/src/main/java", precision, "build/principia-core.jar");
                tool("jar", List.of("--create", "--file", "build/principia-precision.jar",
                        "-C", precision.toString(), "."));
            }
            if (task.equals("test") || task.equals("bench") || task.equals("all")) {
                Path tests = temp.resolve("integration-tests");
                String cp = "build/principia-core.jar" + SEP + "build/principia-precision.jar";
                compile("tests/integration/src/test/java", tests, cp);
                String entry = "industry.integration.SchedulerRegression";
                if (!task.equals("bench")) run(cp + SEP + tests, entry);
                if (!task.equals("test")) run(cp + SEP + tests, entry, "bench");
            }
        } finally {
            try (var paths = Files.walk(temp)) {
                for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
    }
}
