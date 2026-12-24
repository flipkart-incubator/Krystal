package com.flipkart.krystal.keka.rust;

import static org.assertj.core.api.Assertions.assertThat;

import com.flipkart.krystal.keka.rust.ast.Callers.Caller;
import com.flipkart.krystal.keka.rust.cli.RustCompilerMain;
import com.flipkart.krystal.keka.rust.codegen.Naming;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Compiles every {@code .keka} file in {@code keka-samples} (the real, cargo-built samples) and
 * checks the generated Rust against a checked-in "golden" copy under {@code
 * src/test/resources/expected/}.
 *
 * <p>If a golden file doesn't exist yet, this test writes one and fails with instructions to review
 * and commit it - the standard low-maintenance way to bootstrap/update golden tests without
 * hand-authoring expected Rust text.
 */
class RustCompilerGoldenTest {

  private static final Path FIXTURES_DIR = Path.of("../keka-samples/src/main/keka");
  private static final Path EXPECTED_DIR = Path.of("src/test/resources/expected");
  private static final boolean UPDATE_GOLDENS = Boolean.getBoolean("updateRustGoldens");

  @Test
  void compilesAllFixturesWithoutErrors(@TempDir Path outDir) throws IOException {
    boolean ok = RustCompilerMain.compile(FIXTURES_DIR, outDir);
    assertThat(ok).as("compilation should succeed with no diagnostic errors").isTrue();
  }

  @Test
  void generatedRustMatchesGoldenFiles(@TempDir Path outDir) throws IOException {
    boolean ok = RustCompilerMain.compile(FIXTURES_DIR, outDir);
    assertThat(ok).isTrue();

    List<Path> generated = listRsFiles(outDir);
    List<String> missingGolden = new java.util.ArrayList<>();
    List<String> mismatched = new java.util.ArrayList<>();
    for (Path file : generated) {
      Path relative = outDir.relativize(file);
      Path golden = EXPECTED_DIR.resolve(relative);
      String actual = Files.readString(file);
      if (!Files.exists(golden)) {
        Files.createDirectories(golden.getParent());
        Files.writeString(golden, actual);
        missingGolden.add(relative.toString());
        continue;
      }
      String expected = Files.readString(golden);
      if (!expected.equals(actual)) {
        if (UPDATE_GOLDENS) {
          Files.writeString(golden, actual);
        } else {
          mismatched.add(relative.toString());
        }
      }
    }
    if (!missingGolden.isEmpty() && !UPDATE_GOLDENS) {
      throw new AssertionError(
          "Wrote new golden file(s), review and commit them: " + missingGolden);
    }
    assertThat(mismatched).as("generated Rust drifted from golden files").isEmpty();
  }

  @Test
  void everySampleVajramHasAGoldenFile() throws IOException {
    List<String> missing = new java.util.ArrayList<>();
    try (Stream<Path> paths = Files.walk(FIXTURES_DIR)) {
      for (Path source : paths.filter(p -> p.toString().endsWith(".keka")).toList()) {
        Path relativeDir = FIXTURES_DIR.relativize(source).getParent();
        Path golden =
            EXPECTED_DIR.resolve(relativeDir).resolve(Naming.sourceModuleName(source) + ".rs");
        if (!Files.exists(golden)) {
          missing.add(FIXTURES_DIR.relativize(source) + " -> " + EXPECTED_DIR.relativize(golden));
        }
      }
    }
    assertThat(missing).as("sample vajrams without a golden file").isEmpty();
  }

  @Test
  void emittedRustPassesRustcSyntaxCheckWhenAvailable(@TempDir Path tempDir) throws Exception {
    // A real `cargo build` (rather than a bare `rustc` invocation) since the generated crate now
    // depends on the `bumpalo` arena crate for its output arena.
    Assumptions.assumeTrue(commandAvailable("cargo"), "cargo is not available on PATH");
    Assumptions.assumeTrue(supportsRust2024(), "rustc does not support the Rust 2024 edition");
    Path cargoDir = tempDir.resolve("cargo");
    Path sourceDir = tempDir.resolve("vajram");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("hello.keka"),
        """
        package smoke;
        vj hello(count: int32): string inject (console: ConsoleWriter) {{
          console.println("hello"); "hello"
        }}
        """);

    assertThat(RustCompilerMain.compile(sourceDir, cargoDir.resolve("src"))).isTrue();
    Files.writeString(
        cargoDir.resolve("Cargo.toml"),
        """
        [package]
        name = "smoke"
        version = "0.1.0"
        edition = "2024"

        [dependencies]
        futures = "0.3"
        tokio = { version = "1", features = ["rt", "fs"] }
        reqwest = "0.12"
        bumpalo = "3"
        """);

    Process process =
        new ProcessBuilder("cargo", "build")
            .directory(cargoDir.toFile())
            .redirectErrorStream(true)
            .start();
    String output = new String(process.getInputStream().readAllBytes());
    assertThat(process.waitFor()).as(output).isZero();
  }

  @Test
  void permitsCrossCompletionDependenciesAndDefersAsyncDependencyUse(@TempDir Path tempDir)
      throws IOException {
    Path sourceDir = tempDir.resolve("source");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("source.keka"),
        """
        package lifecycle;
        vj laterLeaf(): string~~ { ~~{ "leaf" } }
        """);
    Files.writeString(
        sourceDir.resolve("caller.keka"),
        """
        package lifecycle;
        vj nowCaller(): string~~ {
          value: string = laterLeaf();
          value
        }
        """);
    Path outDir = tempDir.resolve("out");
    assertThat(RustCompilerMain.compile(sourceDir, outDir)).isTrue();
    String caller = Files.readString(outDir.resolve("lifecycle/caller.rs"));
    assertThat(caller).contains("pub async fn call");
    assertThat(caller).contains("let _value_fut = async move {");
    assertThat(caller).contains("let value = _value_fut.clone().await;");
  }

  @Test
  void outsideProcessProcessorGeneratesAggregatingEntrypoint(@TempDir Path tempDir)
      throws IOException {
    Path sourceDir = tempDir.resolve("vajram");
    Path outDir = tempDir.resolve("out");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("first.keka"),
        """
        package external;
        vj first(input: string): string permit `outsideProcess public {
          input
        }
        """);
    Files.writeString(
        sourceDir.resolve("second.keka"),
        """
        package external;
        vj second(): string permit `outsideProcess public {
          "second"
        }
        """);

    assertThat(RustCompilerMain.compile(sourceDir, outDir)).isTrue();
    String main = Files.readString(outDir.resolve("main.rs"));
    assertThat(main).contains("match _vajram.as_str()");
    assertThat(main).contains("usage: <program> <vajram-name> [--input value]...");
    assertThat(main).contains(".strip_prefix(\"--\")");
    assertThat(main).contains(".get(\"input\")");
    assertThat(main).contains("\"first\" =>");
    assertThat(main).contains("\"second\" =>");
    assertThat(main).contains("external::first::first::call(");
    assertThat(main).contains("FirstInputs {");
    assertThat(main).contains("AppContext::new");
    assertThat(main).contains("external::second::second::call(").contains("SecondInputs {}");
  }

  @Test
  void outsideProcessAcceptsRepeatedFlagListInputs(@TempDir Path tempDir) throws IOException {
    Path sourceDir = tempDir.resolve("vajram");
    Path outDir = tempDir.resolve("out");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("join.keka"),
        """
        package external;
        vj join(names: List<string>; counts: List<int>): string permit `outsideProcess public {
          "x"
        }
        """);

    assertThat(RustCompilerMain.compile(sourceDir, outDir)).isTrue();
    assertThat(Files.readString(outDir.resolve("main.rs")))
        .contains(".or_default().push(_value)")
        .contains("names: _arena.alloc(_inputs.get(\"names\").map(")
        .contains(".get(\"counts\")")
        .contains(".parse::<i64>()");
  }

  @Test
  void wasmTargetGeneratesTypedOutsideProcessDispatchers(@TempDir Path tempDir) throws IOException {
    Path sourceDir = tempDir.resolve("vajram");
    Path outDir = tempDir.resolve("out");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("dispatch.keka"),
        """
        package external;
        vj greet(name: string; count: int): string permit `outsideProcess public {
          name
        }
        """);

    assertThat(RustCompilerMain.compile(sourceDir, outDir, RustCompilerMain.Target.WASM)).isTrue();
    assertThat(Files.exists(outDir.resolve("main.rs"))).isFalse();
    assertThat(Files.readString(outDir.resolve("lib.rs"))).contains("pub mod wasm_dispatch;");
    assertThat(Files.readString(outDir.resolve("wasm_dispatch.rs")))
        .contains("use wasm_bindgen::prelude::*;")
        .contains("#[wasm_bindgen]")
        .contains("pub fn outside_process_greet(name: String, count: i64) -> String")
        .contains("name: _arena.alloc(name)")
        .contains("count: _arena.alloc(count)");
    assertThat(Files.readString(outDir.resolve("keka_rt/mod.rs")))
        .contains("WASM prelude")
        .contains("wasm_bindgen_futures::JsFuture")
        .doesNotContain("tokio::")
        .doesNotContain("every generated crate's");
  }

  @Test
  void preservesAnnotationsForEachNamedCaller() {
    var diagnostics = new com.flipkart.krystal.keka.rust.diag.Diagnostics();
    var parsed =
        new com.flipkart.krystal.keka.rust.parse.AstBuilder(diagnostics)
            .build(
                Path.of("callers.keka"),
                """
                package test;
                vj target(): void permit (`first callerA, `second callerB) {{ }}
                """);

    assertThat(diagnostics.hasErrors()).as(diagnostics.all().toString()).isFalse();
    var file = parsed.orElseThrow();
    assertThat(file.vajram().callers())
        .isInstanceOf(com.flipkart.krystal.keka.rust.ast.Callers.Named.class);
    var named = (com.flipkart.krystal.keka.rust.ast.Callers.Named) file.vajram().callers();
    assertThat(named.callers())
        .containsExactly(
            new Caller(
                List.of(
                    new com.flipkart.krystal.keka.rust.ast.VajramAnnotation("first", List.of())),
                "callerA"),
            new Caller(
                List.of(
                    new com.flipkart.krystal.keka.rust.ast.VajramAnnotation("second", List.of())),
                "callerB"));
  }

  @Test
  void preservesProviderAnnotationOnVajram() {
    var diagnostics = new com.flipkart.krystal.keka.rust.diag.Diagnostics();
    var parsed =
        new com.flipkart.krystal.keka.rust.parse.AstBuilder(diagnostics)
            .build(
                Path.of("provider.keka"),
                """
                package test;
                `provider(forScope = REQUEST) vj database(): Database { new Database() }
                """);

    assertThat(diagnostics.hasErrors()).as(diagnostics.all().toString()).isFalse();
    var annotation = parsed.orElseThrow().vajram().annotations().get(0);
    assertThat(annotation.name()).isEqualTo("provider");
    assertThat(annotation.arguments())
        .singleElement()
        .satisfies(
            argument -> {
              assertThat(argument.name()).isEqualTo("forScope");
              assertThat(argument.value())
                  .isEqualTo(new com.flipkart.krystal.keka.rust.ast.Expr.VarUse("REQUEST", false));
            });
  }

  @Test
  void parsesOrderedFieldsAndArrayExpressions() {
    var diagnostics = new com.flipkart.krystal.keka.rust.diag.Diagnostics();
    var parsed =
        new com.flipkart.krystal.keka.rust.parse.AstBuilder(diagnostics)
            .build(
                Path.of("fields.keka"),
"""
                package test;
                vj fields(): void {
                  values: string = ["one", "two"];
  { }
}
                """);

    assertThat(diagnostics.hasErrors()).as(diagnostics.all().toString()).isFalse();
    var file = parsed.orElseThrow();
    assertThat(file.vajram().computedFacets())
        .singleElement()
        .isInstanceOf(com.flipkart.krystal.keka.rust.ast.Field.class);
    var field = (com.flipkart.krystal.keka.rust.ast.Field) file.vajram().computedFacets().get(0);
    assertThat(field.value()).isInstanceOf(com.flipkart.krystal.keka.rust.ast.Expr.Array.class);
  }

  @Test
  void createsSingletonProvidersAndPropagatesContextForInjections(@TempDir Path tempDir)
      throws IOException {
    Path sourceDir = tempDir.resolve("vajram");
    Path outDir = tempDir.resolve("out");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("injected.keka"),
        """
        package injections;
        vj leaf(): string inject (prefix: string) {
          prefix
        }
        vj parent(): string {
          value: string = leaf();
          value
        }
        """);

    assertThat(RustCompilerMain.compile(sourceDir, outDir)).isTrue();
    String generated = Files.readString(outDir.resolve("injections/injected.rs"));
    assertThat(generated)
        .contains("pub struct Leaf_Injections")
        .contains("prefix: Rc<dyn crate::keka_rt::Provider<String>>")
        .contains("InjectionKey::new(\"string\", &[])")
        .contains("fn instance<I: crate::keka_rt::Injector + 'static>")
        .contains("let _deps = Leaf_Injections::instance(_context);")
        .contains("::leaf::call(")
        .contains("_arena,")
        .contains("_context,")
        .contains("_deps.prefix.get()");
  }

  @Test
  void usesFullyQualifiedImportedTypeForInjectionKeys(@TempDir Path tempDir) throws IOException {
    Path sourceDir = tempDir.resolve("vajram");
    Path outDir = tempDir.resolve("out");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("injected.keka"),
        """
        package injections;
        import type ConsoleWriter from lang.process;
        vj logger(): void inject (writer: ConsoleWriter) {
          writer.println("hello")
        }
        """);

    assertThat(RustCompilerMain.compile(sourceDir, outDir)).isTrue();
    assertThat(Files.readString(outDir.resolve("injections/injected.rs")))
        .contains("InjectionKey::new(\"lang.process.ConsoleWriter\", &[])");
  }

  @Test
  void emitsBareExpressionStatementsInLogicBlocks(@TempDir Path tempDir) throws IOException {
    Path sourceDir = tempDir.resolve("vajram");
    Path outDir = tempDir.resolve("out");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("logger.keka"),
        """
        package test;
        vj logger(message: string): void {{
          Console.log(message);
        }}
        """);

    assertThat(RustCompilerMain.compile(sourceDir, outDir)).isTrue();
    assertThat(Files.readString(outDir.resolve("test/logger.rs")))
        .contains("Console.log(_inputs.message);");
  }

  @Test
  void rejectsConflictingOutputCompletionDeclarations(@TempDir Path tempDir) throws IOException {
    for (String out :
        List.of(
            "string",
            "string?",
            "string~",
            "string~~",
            "`now string",
            "`now string?",
            "`now string~")) {
      Path source = Files.createDirectories(tempDir.resolve("src" + out.hashCode()));
      Files.writeString(
          source.resolve("v.keka"), "package completion;\nvj v(): " + out + " {{ \"x\" }}\n");
      // `: T` means now; `now is rejected since it is the default.
      boolean ok = !out.startsWith("`now");
      assertThat(RustCompilerMain.compile(source, tempDir.resolve("out" + out.hashCode())))
          .as(out)
          .isEqualTo(ok);
    }
  }

  @Test
  void onlyBatchAndReqGroupersAreDefined(@TempDir Path tempDir) throws IOException {
    for (String grouper : List.of("batch", "req", "mod", "foo")) {
      Path source = Files.createDirectories(tempDir.resolve("src" + grouper));
      Files.writeString(
          source.resolve("v.keka"),
          "package g;\nvj v(a: `batched string): void { m: Map<#"
              + grouper
              + ", string> = #"
              + grouper
              + "(); { } }\n");
      boolean ok = grouper.equals("batch") || grouper.equals("req");
      assertThat(RustCompilerMain.compile(source, tempDir.resolve("out" + grouper)))
          .as(grouper)
          .isEqualTo(ok);
    }
  }

  @Test
  void callPairsRequestsOfGeneratedVajrams(@TempDir Path tempDir) throws IOException {
    String callee = "vj leaf(x: string): string~ { ~{ x } }\n";
    String[][] cases = {
      {"ok", "r: Call<_, string>... = ...leaf(x =... xs);", "true"},
      {"okExplicit", "r: Call<leaf#req, string>... = ...leaf(x =... xs);", "true"},
      {"handled", "r: Call<_, string?>... = ...leaf(x =... xs);", "true"},
      {"wrongReq", "r: Call<other#req, string>... = ...leaf(x =... xs);", "false"},
      {"single", "r: Call<_, string> = leaf(x = a);", "true"},
      {"singleHandled", "r: Call<_, string?> = leaf(x = a);", "true"},
      {"fanoutMismatch", "r: Call<_, string> = ...leaf(x =... xs);", "false"},
      {"strayInfer", "r: _... = ...leaf(x =... xs);", "false"},
    };
    for (String[] c : cases) {
      Path source = Files.createDirectories(tempDir.resolve("src" + c[0]));
      Files.writeString(
          source.resolve("v.keka"),
          "package c;\n"
              + callee
              + "vj v(a: string): string~ {\n  xs: string... = [a];\n  "
              + c[1]
              + "\n  ~{ a }\n}\n");
      assertThat(RustCompilerMain.compile(source, tempDir.resolve("out" + c[0])))
          .as(c[0])
          .isEqualTo(Boolean.parseBoolean(c[2]));
    }
  }

  @Test
  void generatedTypesNeedADefinedPermittingVajramWithBatchedInputsForBatch(@TempDir Path tempDir)
      throws IOException {
    String vajrams =
        "vj open(x: string): string { x }\n"
            + "vj batchy(x: `batched string): string { x }\n"
            + "vj closed(x: string): string permit (somebodyElse) { x }\n";
    String[][] cases = {
      {"req", "r: open#req", "true"},
      {"batchFromOutside", "b: batchy#batch", "false"},
      {"bareBatchWithoutBatched", "m: Map<#batch, string>", "false"},
      {"undefined", "r: ghost#req", "false"},
      {"batchWithoutBatched", "b: open#batch", "false"},
      {"notPermitted", "r: closed#req", "false"},
      {"bareReq", "r: #req", "true"},
    };
    for (String[] c : cases) {
      Path source = Files.createDirectories(tempDir.resolve("src" + c[0]));
      Files.writeString(
          source.resolve("v.keka"),
          "package g;\n"
              + vajrams
              + "vj user("
              + c[1]
              + "): void {{ }}\n"
              + "vj batchedUser(x: `batched string; own: #batch; qualified: batchedUser#batch): void {{ }}\n");
      assertThat(RustCompilerMain.compile(source, tempDir.resolve("out" + c[0])))
          .as(c[0])
          .isEqualTo(Boolean.parseBoolean(c[2]));
    }
  }

  @Test
  void callerCannotCompleteEarlierThanItsDependency(@TempDir Path tempDir) throws IOException {
    String[][] cases = {
      {"string", "string~", "false"},
      {"string", "string~~", "false"},
      {"string~", "string~~", "false"},
      {"string~", "string", "true"},
      {"string~~", "string~", "true"},
      {"string", "string", "true"},
    };
    for (int i = 0; i < cases.length; i++) {
      Path source = Files.createDirectories(tempDir.resolve("src" + i));
      Files.writeString(
          source.resolve("v.keka"),
          "package dep;\nvj leaf(): "
              + cases[i][1]
              + " { "
              + (cases[i][1].endsWith("~~")
                  ? "~~{ \"x\" }"
                  : cases[i][1].endsWith("~") ? "~{ \"x\" }" : "{ \"x\" }")
              + " }\nvj caller(): "
              + cases[i][0]
              + " { v: string = leaf(); { v } }\n");
      assertThat(RustCompilerMain.compile(source, tempDir.resolve("out" + i)))
          .as(String.join(" <- ", cases[i]))
          .isEqualTo(Boolean.parseBoolean(cases[i][2]));
    }
  }

  /** A fanout completes when its callee does: fanning out over a now vajram stays now. */
  @Test
  void fanoutCompletesWithItsCallee(@TempDir Path tempDir) throws IOException {
    String[][] cases = {
      {"bool", "string", "true"},
      {"bool", "string?", "true"},
      {"bool", "string~", "false"},
      {"bool~", "string~", "true"},
    };
    for (int i = 0; i < cases.length; i++) {
      Path source = Files.createDirectories(tempDir.resolve("src" + i));
      String resultType = cases[i][1].replace("~", "?");
      Files.writeString(
          source.resolve("v.keka"),
          "package dep;\nvj leaf(x: string): "
              + cases[i][1]
              + " { "
              + (cases[i][1].endsWith("~") ? "~{ x }" : "{ x }")
              + " }\nvj caller(): "
              + cases[i][0]
              + " { xs: string... = [\"a\", \"b\"]; vs: "
              + resultType
              + "... = ...leaf(x =... xs); { not vs.is_empty() } }\n");
      assertThat(RustCompilerMain.compile(source, tempDir.resolve("out" + i)))
          .as(String.join(" <- ", cases[i]))
          .isEqualTo(Boolean.parseBoolean(cases[i][2]));
    }
  }

  @Test
  void rejectsScalarFanoutFieldsAndMismatchedDependencyCardinality(@TempDir Path tempDir)
      throws IOException {
    Path scalarSource = tempDir.resolve("scalar");
    Files.createDirectories(scalarSource);
    Files.writeString(
        scalarSource.resolve("scalar.keka"),
"""
        package fanout;
        vj scalar(): void {
          values: string... = "not a collection";
  { }
}
        """);
    assertThat(RustCompilerMain.compile(scalarSource, tempDir.resolve("scalar-out"))).isFalse();

    Path mismatchSource = tempDir.resolve("mismatch");
    Files.createDirectories(mismatchSource);
    Files.writeString(
        mismatchSource.resolve("leaf.keka"),
        """
        package fanout;
        vj leaf(): string { "leaf" }
        """);
    Files.writeString(
        mismatchSource.resolve("parent.keka"),
"""
        package fanout;
        vj parent(): void {
          values: string... = leaf();
  { }
}
        """);
    assertThat(RustCompilerMain.compile(mismatchSource, tempDir.resolve("mismatch-out"))).isFalse();
  }

  @Test
  void lowersReadFileAsStringToTokioUtf8Io(@TempDir Path tempDir) throws IOException {
    Path sourceDir = tempDir.resolve("vajram");
    Path outDir = tempDir.resolve("out");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("reader.keka"),
        """
        package system;
        import vj readFileAsString from lang.fileSystem;
        vj reader(filePath: string): string~<> permit public {
          content: string = readFileAsString(path = filePath);
          ~{ content }
        }
        """);

    assertThat(RustCompilerMain.compile(sourceDir, outDir)).isTrue();
    String reader = Files.readString(outDir.resolve("system/reader.rs"));
    assertThat(reader).contains("tokio::fs::read_to_string(_inputs.filePath.as_str())");
    assertThat(reader).contains("let _content_fut = async move {");
  }

  @Test
  void lowersCallHttpToReqwestNonBlockingGet(@TempDir Path tempDir) throws IOException {
    Path sourceDir = tempDir.resolve("vajram");
    Path outDir = tempDir.resolve("out");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("fetcher.keka"),
        """
        package system;
        import vj callHttp from lang.net;
        vj fetcher(requestUrl: string): string~<> permit public {
          body: string = callHttp(url = requestUrl);
          ~{ body }
        }
        """);

    assertThat(RustCompilerMain.compile(sourceDir, outDir)).isTrue();
    String fetcher = Files.readString(outDir.resolve("system/fetcher.rs"));
    assertThat(fetcher)
        .contains("reqwest::Client::new()")
        .contains(".get(_inputs.requestUrl.as_str())")
        .contains(".header(reqwest::header::USER_AGENT,");
    assertThat(fetcher)
        .contains(".text()")
        .contains(".map_err(|_e| VajramError::from(_e.to_string()))");
    assertThat(fetcher).contains("let _body_fut = async move {");
  }

  @Test
  void lowersCallHttpToBrowserFetchOnWasmTarget(@TempDir Path tempDir) throws IOException {
    Path sourceDir = tempDir.resolve("vajram");
    Path outDir = tempDir.resolve("out");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("fetcher.keka"),
        """
        package system;
        import vj callHttp from lang.net;
        vj fetcher(requestUrl: string): string~<> permit public {
          body: string = callHttp(url = requestUrl);
          ~{ body }
        }
        """);

    assertThat(RustCompilerMain.compile(sourceDir, outDir, RustCompilerMain.Target.WASM)).isTrue();
    String fetcher = Files.readString(outDir.resolve("system/fetcher.rs"));
    assertThat(fetcher)
        .contains("crate::keka_rt::fetch_text(_inputs.requestUrl.as_str())")
        .contains(".await");
  }

  @Test
  void rejectsReadFileAsStringForWasmWithoutEmittingTokioFilesystemIo(@TempDir Path tempDir)
      throws IOException {
    Path sourceDir = tempDir.resolve("vajram");
    Path outDir = tempDir.resolve("out");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("reader.keka"),
        """
        package system;
        import vj readFileAsString from lang.fileSystem;
        vj reader(filePath: string): string {
          readFileAsString(path = filePath)
        }
        """);

    assertThat(RustCompilerMain.compile(sourceDir, outDir, RustCompilerMain.Target.WASM)).isFalse();
    assertThat(Files.exists(outDir.resolve("system/reader.rs"))).isFalse();
  }

  @Test
  void wasmTargetGeneratesAsyncDispatcherForAsyncGraphs(@TempDir Path tempDir) throws IOException {
    Path sourceDir = tempDir.resolve("vajram");
    Path outDir = tempDir.resolve("out");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("dispatch.keka"),
        """
        package external;
        vj greet(name: string): string~<> permit `outsideProcess public {
          ~{ name }
        }
        """);

    assertThat(RustCompilerMain.compile(sourceDir, outDir, RustCompilerMain.Target.WASM)).isTrue();
    assertThat(Files.readString(outDir.resolve("wasm_dispatch.rs")))
        .contains("pub async fn outside_process_greet(name: String) -> String")
        .contains("::call(")
        .contains(".await")
        .contains(".into_iter()");
  }

  @Test
  void startsIndependentFacetsBeforeTheirComputedFieldTasks(@TempDir Path tempDir)
      throws IOException {
    Path sourceDir = tempDir.resolve("vajram");
    Path outDir = tempDir.resolve("out");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("graph.keka"),
        """
        package graph;
        vj firstLeaf(): string~ { ~{ "first" } }
        vj secondLeaf(): string~ { ~{ "second" } }
        vj parent(): string~ {
          first: string = firstLeaf();
          second: string = secondLeaf();
          firstValue: string = first + "";
          secondValue: string = second + "";
          ~{ firstValue }
        }
        """);

    assertThat(RustCompilerMain.compile(sourceDir, outDir)).isTrue();
    String parent = Files.readString(outDir.resolve("graph/graph.rs"));
    // `first`/`second` are independent, and each is wrapped as a `Shared` future so it can be
    // awaited by exactly the facet(s) that need it. `firstValue` only clones+awaits `_first_fut`
    // (never `_second_fut`), and `secondValue` only clones+awaits `_second_fut` - so neither of
    // them can be blocked by the other's dependency, unlike a level-grouped join.
    assertThat(parent).contains("let _first_fut = async move {");
    assertThat(parent).contains("let _second_fut = async move {");
    assertThat(parent)
        .contains(
            "        let _firstValue_needs_first = _first_fut.clone();\n"
                + "        let _firstValue_fut = async move {\n"
                + "            let first = _firstValue_needs_first.await;\n")
        .contains(
            "        let _secondValue_needs_second = _second_fut.clone();\n"
                + "        let _secondValue_fut = async move {\n"
                + "            let second = _secondValue_needs_second.await;\n")
        // Per-input entries are bound from the awaited facet vectors inside the batch loop.
        .contains("let first = match Clone::clone(&first[__i])")
        .contains("Ok(&*_arena.alloc((first.to_string() + \"\")))")
        .doesNotContain("_secondValue_needs_first")
        .doesNotContain("_firstValue_needs_second")
        .contains(
            "let (first, second, firstValue, secondValue) = futures::join!(_first_fut.clone(),"
                + " _second_fut.clone(), _firstValue_fut.clone(), _secondValue_fut.clone());");
    assertThat(parent.indexOf("let _second_fut ="))
        .isLessThan(parent.indexOf("let _firstValue_fut ="));
  }

  @Test
  void eachFacetAwaitsOnlyItsOwnDependenciesNotUnrelatedSiblings(@TempDir Path tempDir)
      throws IOException {
    Path sourceDir = tempDir.resolve("vajram");
    Path outDir = tempDir.resolve("out");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("diamond.keka"),
        """
        package diamond;
        vj leafA(): string~ { ~{ "a" } }
        vj leafB(): string~ { ~{ "b" } }
        vj leafC(): string~ { ~{ "c" } }
        vj diamond(): string~ {
          a: string = leafA();
          b: string = leafB();
          c: string = leafC();
          combined: string = a + b;
          ~{ combined }
        }
        """);

    assertThat(RustCompilerMain.compile(sourceDir, outDir)).isTrue();
    String diamond = Files.readString(outDir.resolve("diamond/diamond.rs"));
    // `combined` depends on both `a` and `b`, but not on the unrelated independent `c` - it must
    // clone+await exactly `_a_fut` and `_b_fut`, and never reference `_c_fut` at all. This is the
    // case the old level-grouped `join!` got wrong: `c` would have shared a level with `a`/`b`
    // and `combined` would have been forced to wait on it regardless.
    assertThat(diamond).contains("let _a_fut = async move {");
    assertThat(diamond).contains("let _b_fut = async move {");
    assertThat(diamond).contains("let _c_fut = async move {");
    assertThat(diamond)
        .contains("let _combined_needs_a = _a_fut.clone();")
        .contains("let _combined_needs_b = _b_fut.clone();")
        .contains("let _combined_fut = async move {\n")
        .contains("let a = _combined_needs_a.await;\n")
        .contains("let b = _combined_needs_b.await;\n")
        .contains("let a = match Clone::clone(&a[__i])")
        .contains("Ok(&*_arena.alloc((a.to_string() + b)))");
    String combinedBody =
        diamond.substring(
            diamond.indexOf("let _combined_fut ="), diamond.indexOf("let (a, b, c, combined)"));
    assertThat(combinedBody).doesNotContain("_c_fut");
    assertThat(diamond)
        .contains(
            "let (a, b, c, combined) = futures::join!(_a_fut.clone(), _b_fut.clone(),"
                + " _c_fut.clone(), _combined_fut.clone());");
  }

  @Test
  void lowersStringConcatenationWithStringInputsToRustStringSlices(@TempDir Path tempDir)
      throws IOException {
    Path sourceDir = tempDir.resolve("vajram");
    Path outDir = tempDir.resolve("out");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("hello.keka"),
        """
        package hello;
        vj greet(name: string): string {
          "Hello, " + name
        }
        """);

    assertThat(RustCompilerMain.compile(sourceDir, outDir)).isTrue();
    assertThat(Files.readString(outDir.resolve("hello/hello.rs")))
        .contains("(\"Hello, \".to_string() + _inputs.name.as_str())");
  }

  @Test
  void lowersChainedStringConcatenationWithTrailingStringLiterals(@TempDir Path tempDir)
      throws IOException {
    Path sourceDir = tempDir.resolve("vajram");
    Path outDir = tempDir.resolve("out");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("hello.keka"),
        """
        package hello;
        vj greet(name: string): string {
          "Hello, " + name + "!"
        }
        """);

    assertThat(RustCompilerMain.compile(sourceDir, outDir)).isTrue();
    assertThat(Files.readString(outDir.resolve("hello/hello.rs")))
        .contains("((\"Hello, \".to_string() + _inputs.name.as_str()) + \"!\")");
  }

  @Test
  void lowersNumericPrimitiveAdditionWithDereferencedBoundaryValues(@TempDir Path tempDir)
      throws IOException {
    Path sourceDir = tempDir.resolve("vajram");
    Path outDir = tempDir.resolve("out");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("math.keka"),
        """
        package math;
        vj sumInts(left: int; right: int): int? { left + right }
        vj sumFloats(left: float; right: float): float { left + right }
        vj sumDoubles(left: double; right: double): double { left + right }
        """);

    assertThat(RustCompilerMain.compile(sourceDir, outDir)).isTrue();
    String generated = Files.readString(outDir.resolve("math/math.rs"));
    // Integer `+` fails the element on overflow; float `+` cannot fail.
    assertThat(generated)
        .contains(
            "match crate::keka_rt::add(crate::keka_rt::v::<i64, _>(_inputs.left),"
                + " crate::keka_rt::v::<i64, _>(_inputs.right))")
        .contains("Err(__e) => break '__item Err(__e)")
        .contains(
            "(crate::keka_rt::v::<f32, _>(_inputs.left) + crate::keka_rt::v::<f32, _>(_inputs.right))")
        .contains(
            "(crate::keka_rt::v::<f64, _>(_inputs.left) + crate::keka_rt::v::<f64, _>(_inputs.right))");
  }

  @Test
  void lowersConcatStringsToRustStringJoin(@TempDir Path tempDir) throws IOException {
    Path sourceDir = tempDir.resolve("vajram");
    Path outDir = tempDir.resolve("out");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("join.keka"),
        """
        package system;
        import vj concatStrings from lang.strings;
        vj join(separator: string): string {
          values: string = ["one", "two"];
          concatStrings(strings = values; separator = separator)
        }
        """);

    assertThat(RustCompilerMain.compile(sourceDir, outDir)).isTrue();
    String join = Files.readString(outDir.resolve("system/join.rs"));
    assertThat(join)
        .contains("values")
        .contains("value.as_str()")
        .contains("collect::<Vec<_>>()")
        .contains("join(_inputs.separator.as_str())");
  }

  @Test
  void emitsOneRustFileForMultipleVajramsInOneSourceFile(@TempDir Path tempDir) throws IOException {
    Path sourceDir = tempDir.resolve("vajram");
    Path outDir = tempDir.resolve("out");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("combined.keka"),
        """
        package combined;
        vj leaf(): string { "leaf" }

        vj caller(): string {
          value: string = leaf();
          value
        }
        """);

    assertThat(RustCompilerMain.compile(sourceDir, outDir)).isTrue();
    assertThat(Files.readString(outDir.resolve("combined/mod.rs"))).contains("pub mod combined;");
    assertThat(Files.exists(outDir.resolve("combined/leaf.rs"))).isFalse();
    assertThat(Files.exists(outDir.resolve("combined/caller.rs"))).isFalse();
    assertThat(Files.readString(outDir.resolve("combined/combined.rs")))
        .contains("pub struct LeafInputs")
        .contains("pub struct CallerInputs")
        .contains("crate::combined::combined::leaf::call(")
        .contains("crate::combined::combined::leaf::LeafInputs {}")
        .doesNotContain("call_one");
  }

  @Test
  void batchesFanoutDependencyInputsIntoOneCalleeInvocation(@TempDir Path tempDir)
      throws IOException {
    Path sourceDir = tempDir.resolve("vajram");
    Path outDir = tempDir.resolve("out");
    Files.createDirectories(sourceDir);
    Files.writeString(
        sourceDir.resolve("fanout.keka"),
        """
        package fanout;
        vj leaf(value: string): string { value }
        vj parent(): List<string> {
          values: string... = ["one", "two"];
          results: string... = leaf(value =... values);
          results
        }
        """);

    assertThat(RustCompilerMain.compile(sourceDir, outDir)).isTrue();
    String generated = Files.readString(outDir.resolve("fanout/fanout.rs"));
    assertThat(generated)
        .contains("leaf::call(")
        .contains("values")
        .contains(".into_iter()")
        .contains(".map(|_it|")
        .contains("LeafInputs {")
        .contains("value: _arena.alloc(_it)")
        .doesNotContain("futures::future::join_all");
  }

  @Test
  void parsesAnnotationDefinitions() {
    var diagnostics = new com.flipkart.krystal.keka.rust.diag.Diagnostics();
    var parsed =
        new com.flipkart.krystal.keka.rust.parse.AstBuilder(diagnostics)
            .buildSource(
                Path.of("defs.keka"),
                """
                package test;
                `target(kinds = [VAJRAM]) `type table(name: string, indexed: bool = false, sizes: [int32] = [1, 2 mul 3],)
                `type marker()
                `type flag
                vj v(): void {{ }}
                """);

    assertThat(diagnostics.hasErrors()).as(diagnostics.all().toString()).isFalse();
    assertThat(parsed.vajrams()).hasSize(1);
    var table = parsed.annotationDefs().get(0).definition();
    assertThat(table.name()).isEqualTo("table");
    assertThat(table.metaAnnotations()).extracting(a -> a.name()).containsExactly("target");
    assertThat(table.parameters())
        .extracting(p -> p.name())
        .containsExactly("name", "indexed", "sizes");
    assertThat(table.parameters().get(0).defaultValue()).isNull();
    assertThat(table.parameters().get(2).type().name()).isEqualTo("List");
    assertThat(parsed.annotationDefs().get(1).definition().parameters()).isEmpty();
    assertThat(parsed.annotationDefs().get(2).definition().name()).isEqualTo("flag");
    assertThat(parsed.annotationDefs().get(2).definition().parameters()).isEmpty();
  }

  @Test
  void annotationArgumentsMustBeConstantSyntax() {
    for (String argument : List.of("foo()", "new Foo()", "a.b()", "not true", "#req")) {
      var diagnostics = new com.flipkart.krystal.keka.rust.diag.Diagnostics();
      new com.flipkart.krystal.keka.rust.parse.AstBuilder(diagnostics)
          .buildSource(
              Path.of("args.keka"),
              "package test;\n`tag(value = " + argument + ") vj v(): void {{ }}\n");
      assertThat(diagnostics.hasErrors()).as(argument).isTrue();
    }
  }

  @Test
  void validatesUsesOfDefinedAnnotations() {
    String definitions =
        "package test;\n"
            + "`target(kinds = [VAJRAM]) `type table(name: string, indexed: bool = false, sizes: [int32] = [1])\n"
            + "`target(kinds = [INPUT]) `type column(name: string)\n"
            + "`type untargeted()\n";
    record Case(String use, String expectedError) {}
    for (Case testCase :
        List.of(
            new Case("`table(name = \"a\" + \"b\", sizes = [2 mul 3, 4])", null),
            new Case("`table(name = \"a\", indexed = true)", null),
            new Case("`table(indexed = true)", "missing required parameter 'name'"),
            new Case("`table(name = \"a\", color = \"red\")", "has no parameter 'color'"),
            new Case("`table(name = \"a\", name = \"b\")", "more than once"),
            new Case("`table(name = 5)", "must be a constant of type 'string'"),
            new Case(
                "`table(name = \"a\", sizes = [\"x\"])", "must be a constant of type '[int32]'"),
            new Case(
                "`table(name = \"a\", sizes = [3000000000])",
                "must be a constant of type '[int32]'"),
            new Case("`table(name = SOME_NAME)", "must be a constant of type 'string'"),
            new Case("`table(name = \"a\" mul 2)", "operands it does not support"),
            new Case("`column(name = \"a\")", "cannot be applied to a vajram"),
            new Case("`untargeted()", "allowed nowhere"),
            new Case("`unknownBuiltin(anything = 1)", null))) {
      var diagnostics = new com.flipkart.krystal.keka.rust.diag.Diagnostics();
      var parsed =
          new com.flipkart.krystal.keka.rust.parse.AstBuilder(diagnostics)
              .buildSource(
                  Path.of("uses.keka"), definitions + testCase.use() + " vj v(): void {{ }}\n");
      assertThat(diagnostics.hasErrors()).as(diagnostics.all().toString()).isFalse();
      var table =
          com.flipkart.krystal.keka.rust.resolve.SymbolTable.build(
              parsed.vajrams(), parsed.annotationDefs(), diagnostics);
      com.flipkart.krystal.keka.rust.resolve.Resolver.validate(
          parsed.vajrams(), table, diagnostics);
      if (testCase.expectedError() == null) {
        assertThat(diagnostics.hasErrors()).as(testCase.use() + diagnostics.all()).isFalse();
      } else {
        assertThat(diagnostics.all().toString())
            .as(testCase.use())
            .contains(testCase.expectedError());
      }
    }
  }

  @Test
  void checksAnnotationTargetsAtEverySite() {
    String template =
        """
        @@PACKAGE@@ package test;
        `target(kinds = [PACKAGE]) `type pkgTag
        `target(kinds = [VAJRAM]) `type vajTag
        `target(kinds = [INPUT]) `type inTag
        `target(kinds = [OUTPUT]) `type outTag
        `target(kinds = [FACET]) `type facetTag
        `target(kinds = [DEPENDENCY]) `type depTag
        `target(kinds = [USAGE]) `type callersTag
        `target(kinds = [INJECTION]) `type injTag
        vj other(a: string): string { a }
        @@VAJRAM@@ vj v(a: @@INPUT@@ string): @@OUTPUT@@ string
            inject (logger: @@INJECTION@@ Logger) permit @@USAGE@@ public {
          x: @@FACET@@ string = "a";
          d: @@DEPENDENCY@@ string = other(a = "x");
          d
        }
        """;
    java.util.Map<String, String> correct =
        java.util.Map.of(
            "PACKAGE", "`pkgTag",
            "VAJRAM", "`vajTag",
            "INPUT", "`inTag",
            "OUTPUT", "`outTag",
            "FACET", "`facetTag",
            "DEPENDENCY", "`depTag",
            "USAGE", "`callersTag",
            "INJECTION", "`injTag");
    java.util.Map<String, String> siteNames =
        java.util.Map.of(
            "PACKAGE", "a package",
            "VAJRAM", "a vajram",
            "INPUT", "an input",
            "OUTPUT", "an output",
            "FACET", "a facet",
            "DEPENDENCY", "a dependency",
            "USAGE", "the usage of a permit clause",
            "INJECTION", "an injection");
    // Every annotation at its own site is accepted.
    assertThat(diagnoseSource(fill(template, correct)).all().toString()).isEqualTo("[]");
    // A wrong-target annotation at any one site is rejected, naming that site.
    for (String site : correct.keySet()) {
      java.util.Map<String, String> wrong = new java.util.HashMap<>(correct);
      wrong.put(site, site.equals("INPUT") ? "`facetTag" : "`inTag");
      assertThat(diagnoseSource(fill(template, wrong)).all().toString())
          .as(site)
          .contains("cannot be applied to " + siteNames.get(site));
    }
  }

  @Test
  void parsesModels() {
    var diagnostics = new com.flipkart.krystal.keka.rust.diag.Diagnostics();
    var parsed =
        new com.flipkart.krystal.keka.rust.parse.AstBuilder(diagnostics)
            .buildSource(
                Path.of("models.keka"),
"""
                package test;
                import model Money from other.pkg;
                model Money(amountMinor: int64; currency: string = "USD";)
                model Account(
                  id: string;
                  tier: `range(min = 0) int32 = 1 mul 2;
                  nickname: string?;
                  history: List<Money>
                )
                model Empty()
                vj v(): void {
                  a: Account = new Account(id = "x"; history = []);
  { }
}
                """);

    assertThat(diagnostics.hasErrors()).as(diagnostics.all().toString()).isFalse();
    assertThat(parsed.models())
        .extracting(m -> m.model().name())
        .containsExactly("Money", "Account", "Empty");
    var account = parsed.models().get(1).model();
    assertThat(account.fields().get(1).annotations())
        .extracting(a -> a.name())
        .containsExactly("range");
    assertThat(account.fields().get(1).defaultValue())
        .isInstanceOf(com.flipkart.krystal.keka.rust.ast.Expr.BinaryOp.class);
    assertThat(account.fields().get(2).type().errable()).isTrue();
    assertThat(account.fields().get(3).type().name()).isEqualTo("List");
    assertThat(parsed.models().get(2).model().fields()).isEmpty();
    var field =
        (com.flipkart.krystal.keka.rust.ast.Field)
            parsed.vajrams().get(0).vajram().computedFacets().get(0);
    assertThat(field.value()).isInstanceOf(com.flipkart.krystal.keka.rust.ast.Expr.NewModel.class);
    var newModel = (com.flipkart.krystal.keka.rust.ast.Expr.NewModel) field.value();
    assertThat(newModel.arguments()).extracting(a -> a.name()).containsExactly("id", "history");
  }

  @Test
  void validatesModels() {
    record Case(String source, String expectedError) {}
    String money = "`val model Money(amountMinor: int64; currency: string = \"USD\")\n";
    String vajram = "vj v(): void {{ }}\n";
    for (Case testCase :
        List.of(
            new Case(
                money
                    + "`val model Account(id: string; balance: Money; nick: string?; hist: List<Money>; m: Map<string, Money>; t: int32 = 1 + 2; f: float64 = 3)\n"
                    + vajram,
                null),
            new Case(
                "`val model A(x: string; x: string)\n" + vajram,
                "declares field 'x' more than once"),
            new Case("`val model A(x: Foo)\n" + vajram, "Unknown type 'Foo'"),
            new Case("`val model A(x: #req)\n" + vajram, "cannot be a generated type"),
            new Case("`val model A(x: List<string, string>)\n" + vajram, "takes 1 type argument"),
            new Case("`val model A(x: string<int32>)\n" + vajram, "takes no type arguments"),
            new Case(
                "`val model A(x: int32 = \"s\")\n" + vajram, "must be a constant of type 'int32'"),
            new Case(
                money + "`val model A(m: Money = 5)\n" + vajram,
                "defaults are limited to primitives"),
            new Case(
                "`val model A(b: B)\n`val model B(a: A)\n" + vajram,
                "contains itself (A -> B -> A)"),
            new Case("`val model A(self: A?)\n" + vajram, "contains itself (A -> A)"),
            new Case("`val model A(children: List<A>)\n" + vajram, null),
            new Case("`val model A(m: Map<float64, string>)\n" + vajram, "must be hashable"),
            new Case(
                "`val model A(x: string)\n`val model A(y: string)\n" + vajram,
                "Duplicate model name 'A'"),
            new Case(
                "`val model v(x: string)\n" + vajram, "clashes with the model of the same name"),
            new Case("`union `val model A(x: string)\n" + vajram, "lists its variants in braces"),
            new Case("`type union()\n" + vajram, "built into the language"),
            new Case("vj w(a: `union string): void {{ }}\n", "cannot be applied to an input"),
            new Case(money + "vj w(): void { m: Money = new Money(amountMinor = 1); { } }\n", null),
            new Case(
                money + "vj w(): void { m: Money = new Money(amountMinor = 1; color = 2); { } }\n",
                "has no field 'color'"),
            new Case(
                money
                    + "vj w(): void { m: Money = new Money(amountMinor = 1; amountMinor = 2); { } }\n",
                "is set twice"),
            new Case(
                money + "vj w(): void { m: Money = new Money(currency = \"EUR\"); { } }\n",
                "Field 'amountMinor' of model 'Money' has no default"),
            new Case(
                money + "vj w(): void { m: Money = new Money(5); { } }\n",
                "Create model 'Money' with named fields"),
            new Case(
                money + "vj w(): void { m: Money = new Money(); { } }\n",
                "Field 'amountMinor' of model 'Money' has no default"),
            new Case(
                "`val model D(a: int32 = 1; b: string = \"x\")\nvj w(): void { d: D = new D(); { } }\n",
                null),
            new Case(
                "vj w(): void { n: Nope = new Nope(a = 1); { } }\n", "Unknown model 'Nope'"))) {
      var diagnostics = diagnoseSource("package test;\n" + testCase.source());
      if (testCase.expectedError() == null) {
        assertThat(diagnostics.all().toString()).as(testCase.source()).isEqualTo("[]");
      } else {
        assertThat(diagnostics.all().toString())
            .as(testCase.source())
            .contains(testCase.expectedError());
      }
    }
  }

  @Test
  void validatesKindsAndOwnership() {
    record Case(String source, String expectedError) {}
    String tx =
        "`obj `explicitEnd(Must) model Tx(id: string) {\n"
            + "  *end commit(after: string): string { after }\n"
            + "  vj *touch(): void {{ }}\n"
            + "  *vj publish(topic: string): void {{ }}\n"
            + "  vj label(): string { id }\n"
            + "}\n"
            + "vj begin(): Tx { new Tx(id = \"t\") }\n"
            + "vj work(tx: *Tx): string { tx.id }\n"
            + "vj peek(tx: Tx): string { tx.id }\n"
            + "vj finish(tx: `own Tx; after: string): string { tx.commit(after = after) }\n";
    String list =
        "`val model Item(name: string)\n"
            + "vj fill(items: *List<Item>): string { \"ok\" }\n"
            + "vj read(items: List<Item>): string { \"ok\" }\n"
            + "vj readAfter(items: List<Item>; after: string): string { after }\n";
    for (Case testCase :
        List.of(
            // Kinds.
            new Case("model A(x: string)\n", "must declare its kind"),
            new Case("`val `obj model A(x: string)\n", "declares both `val and `obj"),
            new Case("`val `explicitEnd(Must) model A(x: string)\n", "only an object model can be"),
            new Case("`obj `MustConsume model A(x: string)\n", "is now `explicitEnd(Must)"),
            new Case("`obj `explicitEnd(May) model A(x: string)\n", "May) by default"),
            new Case("`obj `explicitEnd(Unknown) model A(x: string)\n", "only on type parameters"),
            new Case(
                "`obj model S(x: string)\n`val model V(s: S)\n",
                "Value model 'V' cannot hold an object"),
            new Case(
                "`obj model S(x: string)\n`val model V(s: List<S>)\n",
                "Value model 'V' cannot hold an object"),
            new Case("`obj model S(x: string)\n`obj model H(s: S)\n", null),
            new Case(
                "`obj `explicitEnd(Must) model T(x: string)\n`obj model H(t: T)\n",
                "so it must be `explicitEnd(Must) too"),
            new Case(
                "`obj `explicitEnd(Must) model T(x: string)\n`obj model H(t: List<T>)\n",
                "containers of such values are not supported yet"),
            new Case("`val model A(x: *string)\n", "cannot be marked '*'"),
            new Case(
                "`val model A(x: string)\nvj v(a: List<*A>): void {{ }}\n",
                "A type argument of input 'a' cannot be marked '*'"),
            new Case(
                "`obj model S(x: string)\n"
                    + "vj v(s: S): string permit `outsideProcess public { \"x\" }\n",
                "objects cannot cross a process boundary"),
            new Case(
                "`val model A(x: string)\nvj v(a: `own A): void {{ }}\n",
                "`own on input 'a' has no effect"),
            new Case("`val `own model A(x: string)\n", "cannot be applied to a model"),
            // Write borrows.
            new Case(
                list
                    + "vj v(): string { items: *List<Item> = []; r: string = fill(items = *items); r }\n",
                null),
            new Case(
                list
                    + "vj v(): string { items: *List<Item> = []; r: string = fill(items = items); r }\n",
                "write '*items' at the call site"),
            new Case(
                list
                    + "vj v(): string { items: List<Item> = []; r: string = fill(items = *items); r }\n",
                "'items' is not mutable"),
            new Case(
                list
                    + "vj v(): string { items: *List<Item> = []; r: string = read(items = *items); r }\n",
                "is not declared '*List'"),
            new Case(
                list
                    + "vj v(): string { items: *List<Item> = []; a: string = fill(items = *items); b: string = read(items = items); a }\n",
                "and the two can run concurrently"),
            new Case(
                list
                    + "vj v(): string { items: *List<Item> = []; a: string = fill(items = *items); b: string = readAfter(items = items; after = a); b }\n",
                null),
            // Values that must be ended explicitly.
            new Case(
                tx
                    + "*vj v(): string { t: *Tx = begin(); w: string = work(tx = *t); c: string = t.commit(after = w); c }\n",
                null),
            new Case(
                tx + "vj v(): string { t: Tx = begin(); p: string = peek(tx = t); p }\n",
                "must be ended explicitly, but is never ended or moved"),
            new Case(
                tx
                    + "*vj v(): string { t: Tx = begin(); a: string = t.commit(after = \"x\"); b: string = t.commit(after = a); b }\n",
                "is ended or moved more than once"),
            new Case(
                tx
                    + "*vj v(): string { t: *Tx = begin(); w: string = work(tx = *t); c: string = t.commit(after = \"x\"); c }\n",
                "every use must complete before that"),
            new Case(
                tx
                    + "*vj v(): string { t: Tx = begin(); c: string = t.commit(after = \"x\"); t.id }\n",
                "every use must complete before that"),
            new Case(
                tx + "*vj v(t: Tx): string { c: string = t.commit(after = \"x\"); c }\n",
                "'t' is borrowed, so it cannot be ended or moved"),
            new Case(
                tx + "vj v(t: `own Tx): string { \"done\" }\n",
                "'t' (Tx) must be ended explicitly"),
            new Case(tx + "vj v(): Tx { t: Tx = begin(); t }\n", null),
            new Case(
                tx + "vj v(): string { t: Tx = begin(); alias: Tx = t; \"x\" }\n",
                "'t' (Tx) must be ended explicitly"),
            new Case(
                tx
                    + "*vj v(): string { t: Tx = begin(); mine: `own Tx = t; c: string = finish(tx = mine; after = \"x\"); c }\n",
                null),
            // Ending through an unnamed facet, or by delegating the output.
            new Case(
                tx + "*vj v(): string { t: Tx = begin(); t.commit(after = \"x\"); \"done\" }\n",
                null),
            new Case(tx + "*vj v(): string { t: Tx = begin(); t.commit(after = \"x\") }\n", null),
            // Methods.
            new Case(tx + "vj v(t: Tx): string { t.label() }\n", null),
            new Case(tx + "vj v(t: Tx): string { (t.label()) + \"!\" }\n", null),
            new Case(tx + "vj v(t: Tx): string { t.nope() }\n", "Model 'Tx' has no method 'nope'"),
            new Case(tx + "vj v(t: *Tx): void { t.*touch(); }\n", null),
            new Case(tx + "vj v(t: Tx): void { t.publish(topic = \"x\"); }\n", null),
            new Case(tx + "vj v(t: *Tx): void { t.touch(); }\n", "write '.*touch(...)'"),
            new Case(tx + "vj v(t: Tx): string { t.*label() }\n", "is not declared '*label'"),
            new Case(tx + "vj v(t: Tx): void { t.*touch(); }\n", "'t' is not mutable"),
            new Case(
                "`val model A(x: string) { end close(): void {{ }} }\n",
                "Value model 'A' cannot have ending vajram 'close'"),
            new Case(
                "`obj model A(x: string) { end { } *end { } }\n",
                "declares more than one default end"),
            new Case(
                "`val model A(x: string) { vj x(): string { \"s\" } }\n",
                "has the name of a field"),
            new Case(
                "`val model A(x: string) { vj f(x: string): string { x } }\n",
                "hides the field of the same name"),
            new Case("`val model A(x: string) { *vj *f(): string { x } }\n", null),
            new Case("`val model A(x: string) { vj *f(): string { x } }\n", null),
            new Case(
                "`val model A(x: string) { *vj f(*this): string { x } }\n", "mismatched input"),
            new Case(
                "`val model A(x: string) { *vj f(this: A): string { x } }\n", "'this' is implicit"),
            // Models implementing models.
            new Case(
                "`val model A(x: string) permit public impl:package { vj f(): string; }\n"
                    + "`val model B(x: string) impl A { vj f(): string { x } }\n",
                null),
            new Case(
                "`val model A(x: string) { vj f(): string; }\n"
                    + "`val model B(x: string) impl A\n",
                "must provide method 'f'"),
            new Case(
                "`val model A(x: string)\n`val model B(y: string) impl A\n",
                "repeats its field 'x: string'"),
            new Case(
                "`val model A(x: string)\n`obj model B(x: string) impl A\n", "so it has its kind"),
            new Case(
                "`val model A(x: string) permit public impl:(C)\n`val model B(x: string) impl A\n",
                "its permission allows only [C]"),
            new Case(
                "`val model A(x: string) { vj f(): string; }\nvj v(a: A): string { a.f() }\n",
                "has no body: calling it needs dispatch"))) {
      var diagnostics = diagnoseSource("package test;\n" + testCase.source());
      if (testCase.expectedError() == null) {
        assertThat(diagnostics.all().toString()).as(testCase.source()).isEqualTo("[]");
      } else {
        assertThat(diagnostics.all().toString())
            .as(testCase.source())
            .contains(testCase.expectedError());
      }
    }
  }

  @Test
  void enforcesCallerPermissionLevels(@TempDir Path tempDir) throws IOException {
    String caller = "vj user(): string { v: string = leaf(); v }\n";
    // {permit clause, where the caller is, whether it compiles}
    String[][] cases = {
      {"permit private", "sameFile", "true"},
      {"permit private", "samePackage", "false"},
      {"", "samePackage", "true"},
      {"", "otherPackage", "true"}, // without permit, a vajram is module
      {"permit package", "otherPackage", "false"},
      {"permit module", "otherPackage", "true"},
      {"permit public", "otherPackage", "true"},
    };
    for (int i = 0; i < cases.length; i++) {
      String[] c = cases[i];
      Path source = Files.createDirectories(tempDir.resolve("src" + i));
      String leaf = "vj leaf(): string " + c[0] + " {{ \"x\" }}\n";
      Files.createDirectories(source.resolve("a"));
      Files.createDirectories(source.resolve("b"));
      switch (c[1]) {
        case "sameFile" ->
            Files.writeString(source.resolve("a/a.keka"), "package a;\n" + leaf + caller);
        case "samePackage" -> {
          Files.writeString(source.resolve("a/a.keka"), "package a;\n" + leaf);
          Files.writeString(source.resolve("a/user.keka"), "package a;\n" + caller);
        }
        default -> {
          Files.writeString(source.resolve("a/a.keka"), "package a;\n" + leaf);
          Files.writeString(source.resolve("b/user.keka"), "package b;\n" + caller);
        }
      }
      assertThat(RustCompilerMain.compile(source, tempDir.resolve("out" + i)))
          .as(c[0] + " / " + c[1])
          .isEqualTo(Boolean.parseBoolean(c[2]));
    }
  }

  @Test
  void validatesEffects() {
    record Case(String source, String expectedError) {}
    String store =
        "*vj insert(row: string): string { row }\n"
            + "`idempotent *vj upsert(row: string): string { row }\n"
            + "vj fill(items: *List<string>): string { \"ok\" }\n"
            + "`pure vj twice(x: string): string { x + x }\n";
    for (Case testCase :
        List.of(
            new Case(
                store + "vj save(row: string): string { r: string = insert(row = row); r }\n",
                null),
            new Case(
                store
                    + "vj save(row: string): string permit public { r: string = insert(row = row); r }\n",
                "declare it '*vj save'"),
            new Case(
                store
                    + "*vj save(row: string): string permit public { r: string = insert(row = row); r }\n",
                null),
            new Case(
                store
                    + "vj local(): string permit public { items: *List<string> = []; r: string = fill(items = *items); r }\n",
                null),
            new Case(
                store + "`idempotent vj save(row: string): string { row }\n",
                "applies only to a vajram with an effect"),
            new Case(
                store + "`idempotent *vj save(items: *List<string>): string { \"x\" }\n",
                "mutation is never idempotent"),
            new Case(
                store
                    + "`idempotent *vj save(row: string): string { r: string = insert(row = row); r }\n",
                "whose effect is not"),
            new Case(
                store
                    + "`idempotent *vj save(row: string): string { r: string = upsert(row = row); r }\n",
                null),
            new Case(
                store + "`pure vj p(row: string): string { r: string = twice(x = row); r }\n",
                null),
            new Case(
                store + "`pure vj p(row: string): string { r: string = insert(row = row); r }\n",
                "cannot have an effect"),
            new Case(
                store
                    + "vj reader(x: string): string { x }\n"
                    + "`pure vj p(row: string): string { r: string = reader(x = row); r }\n",
                "which is not `pure"),
            new Case(
                "`pure vj p(): string inject (console: ConsoleWriter) { \"x\" }\n",
                "may inject only value models"))) {
      var diagnostics = diagnoseSource("package test;\n" + testCase.source());
      if (testCase.expectedError() == null) {
        assertThat(diagnostics.all().toString()).as(testCase.source()).isEqualTo("[]");
      } else {
        assertThat(diagnostics.all().toString())
            .as(testCase.source())
            .contains(testCase.expectedError());
      }
    }
  }

  @Test
  void validatesCallsFromLogicBlocks() {
    record Case(String source, String expectedError) {}
    String lib =
        "import vj max from lang.math;\n"
            + "import vj round from lang.math;\n"
            + "vj twice(x: int64): int64? { x + x }\n"
            + "vj add2(a: int64, b: int64): int64? { a + b }\n"
            + "vj slow(x: string): string~ { ~{ x } }\n"
            + "*vj write(x: string): string { x }\n"
            + "vj hidden(x: string): string permit (nobody) { x }\n";
    for (Case testCase :
        List.of(
            new Case(lib + "vj v(a: int64): int64? { (twice(x = a)) }\n", null),
            new Case(lib + "vj v(a: int64): int64? { add2(a, 1) }\n", null),
            new Case(lib + "vj v(a: float64): int64 { max(1, round(a)) }\n", null),
            new Case(lib + "vj v(a: int64): int64? { twice(a) }\n", "binds its inputs by name"),
            new Case(
                lib + "vj v(a: int64): int64? { (add2(a = a; b = 1)) }\n",
                "binds its inputs by position"),
            new Case(lib + "vj v(a: int64): int64? { add2(a) }\n", "takes 2 argument(s)"),
            new Case(lib + "vj v(a: int64): int64? { (twice(y = a)) }\n", "has no input 'y'"),
            new Case(lib + "vj v(a: string): string~ { ~{ slow(x = a) } }\n", "is not now"),
            new Case(lib + "vj v(a: string): string { (write(x = a)) }\n", "has an effect"),
            new Case(lib + "vj v(a: string): string { (hidden(x = a)) }\n", "does not permit"),
            new Case(lib + "vj v(a: string): string { println(a) }\n", "is not a vajram"),
            new Case(lib + "vj v(a: int64): int64 { round(a) }\n", "rounds a float"),
            new Case(lib + "vj v(a: int64; b: int32): int64 { max(a, b) }\n", "same type"),
            new Case(
                "vj p(x: int64): int64 { (q(x = x)) }\n" + "vj q(x: int64): int64 { (p(x = x)) }\n",
                "cannot be recursive"))) {
      var diagnostics = diagnoseSource("package test;\n" + testCase.source());
      if (testCase.expectedError() == null) {
        assertThat(diagnostics.all().toString()).as(testCase.source()).isEqualTo("[]");
      } else {
        assertThat(diagnostics.all().toString())
            .as(testCase.source())
            .contains(testCase.expectedError());
      }
    }
  }

  @Test
  void writesTheOutputLogicAfterTheFacets() {
    String leaf = "vj leaf(x: int64): int64 { x }\n";
    for (String[] c :
        new String[][] {
          {"vj v(a: int64): int64 { a }\n", null},
          {"vj v(a: int64): int64 { a }\n", null},
          {"vj v(): void { }\n", null},
          {"vj v(): void {{ }}\n", null},
          {leaf + "vj v(a: int64): int64 { r: int64 = leaf(x = a); r }\n", null},
          {leaf + "vj v(a: int64): int64 { r: int64 = leaf(x = a); r }\n", null},
          // a lone call delegates, written directly or in a block
          {leaf + "vj v(a: int64): int64 { r: int64 = leaf(x = a); leaf(x = r) }\n", null},
          {leaf + "vj v(a: int64): int64 { r: int64 = leaf(x = a); leaf(x = r) }\n", null},
          // a declaration inside the output block is a local, not a facet
          {leaf + "vj v(a: int64): int64 {{ r: int64 = (leaf(x = a)); r }}\n", null},
          // expressions and `err` written directly in the body are unnamed facets
          {"err Boom()\nvj v(a: int64): int64? { err new Boom(); a }\n", null},
          {
            "err Bad()\nvj v(a: int64): int64? { if (a lt 0) { err new Bad(); } else { }; a }\n",
            null
          },
          {"vj v(a: int64): int64 { x: int64 = a; y: int64 = x; }\n", "gives no value"},
          // a vajram call written directly is an unnamed dependency, never an inline call: it may
          // be soon or have an effect, and the output waits for it
          {
            "*vj save(x: int64): string~ { ~{ \"ok\" } }\n"
                + "*vj v(a: int64): int64~ { save(x = a); a }\n",
            null
          },
          {
            "*vj save(x: int64): string~ { ~{ \"ok\" } }\n"
                + "*vj v(a: int64): int64~ { xs: int64... = [a]; ...save(x =... xs); a }\n",
            null
          },
          {
            "vj check(x: int64): string? { \"ok\" }\n"
                + "vj v(a: int64): int64 { check(x = a); a }\n",
            "name the call"
          },
          {
            "vj check(x: int64): string? { \"ok\" }\n"
                + "vj v(a: int64): int64? { check(x = a); a }\n",
            null
          },
          {"err Boom()\nvj v(a: int64): int64? {{ err new Boom(); a }}\n", null},
        }) {
      String all = diagnoseSource("package test;\n" + c[0]).all().toString();
      if (c[1] == null) {
        assertThat(all).as(c[0]).isEqualTo("[]");
      } else {
        assertThat(all).as(c[0]).contains(c[1]);
      }
    }
  }

  @Test
  void validatesOperators() {
    record Case(String source, String expectedError) {}
    String leaf = "vj leaf(x: int64): int64 { x }\n";
    for (Case testCase :
        List.of(
            new Case("vj v(a: int64; b: int64): bool { a lt b and a not eq b }\n", null),
            new Case("vj v(a: int32; b: int64): bool { a lt b }\n", "same type"),
            new Case("vj v(a: int64): int64 { a + 1 }\n", "must be errable"),
            new Case("vj v(a: int64): int64? { a + 1 }\n", null),
            new Case("vj v(a: int64): int64 { a div 2 }\n", null),
            new Case("vj v(a: int64; b: int64): int64 { a div b + 1 }\n", "is errable"),
            new Case("vj v(a: string?): bool { a eq \"x\" }\n", "is errable"),
            new Case("vj v(a: int64; b: int64): bool { a and b }\n", "needs bools"),
            new Case("vj v(a: string): bool { not a }\n", "'not' needs a bool"),
            new Case("vj v(a: bool): bool { a sub a }\n", "needs numbers"),
            new Case("vj v(a: float64): float64 { a mul 2 sub -0.5 }\n", null),
            new Case("vj v(a: int64): float64? { a mul 2.5 }\n", "same type"),
            new Case("vj v(a: string; n: int32): string { a + n }\n", null),
            new Case(
                leaf + "vj v(a: int64): int64? { r: int64 = leaf(x = a + 1); r }\n",
                "rather than in a resolver"))) {
      var diagnostics = diagnoseSource("package test;\n" + testCase.source());
      if (testCase.expectedError() == null) {
        assertThat(diagnostics.all().toString()).as(testCase.source()).isEqualTo("[]");
      } else {
        assertThat(diagnostics.all().toString())
            .as(testCase.source())
            .contains(testCase.expectedError());
      }
    }
  }

  @Test
  void parsesOperatorPrecedenceAndNegatedComparisons() {
    var diagnostics = new com.flipkart.krystal.keka.rust.diag.Diagnostics();
    var parsed =
        new com.flipkart.krystal.keka.rust.parse.AstBuilder(diagnostics)
            .buildSource(
                Path.of("ops.keka"),
                """
                package test;
                vj v(a: int64; b: int64; c: int64): bool {
                  a + b mul c lt 10 or (a sub b) div c not eq -1 and 1.5 gt 0.5
                }
                """);
    assertThat(diagnostics.hasErrors()).as(diagnostics.all().toString()).isFalse();
    var output =
        (com.flipkart.krystal.keka.rust.ast.OutputBlock.Logic)
            parsed.vajrams().get(0).vajram().outputBlock();
    var root =
        (com.flipkart.krystal.keka.rust.ast.Expr.BinaryOp) output.body().yield().values().get(0);
    // `or` binds loosest; `and` binds tighter than `or`.
    assertThat(root.operator()).isEqualTo("||");
    var lessThan = (com.flipkart.krystal.keka.rust.ast.Expr.BinaryOp) root.left();
    assertThat(lessThan.operator()).isEqualTo("<");
    var sum = (com.flipkart.krystal.keka.rust.ast.Expr.BinaryOp) lessThan.left();
    assertThat(sum.operator()).isEqualTo("+");
    assertThat(((com.flipkart.krystal.keka.rust.ast.Expr.BinaryOp) sum.right()).operator())
        .isEqualTo("*");
    var and = (com.flipkart.krystal.keka.rust.ast.Expr.BinaryOp) root.right();
    assertThat(and.operator()).isEqualTo("&&");
    assertThat(and.left()).isInstanceOf(com.flipkart.krystal.keka.rust.ast.Expr.Not.class);
    var negated = (com.flipkart.krystal.keka.rust.ast.Expr.Not) and.left();
    var equality = (com.flipkart.krystal.keka.rust.ast.Expr.BinaryOp) negated.operand();
    assertThat(equality.operator()).isEqualTo("==");
    assertThat(equality.right())
        .isEqualTo(new com.flipkart.krystal.keka.rust.ast.Expr.IntLiteral("-1"));
    assertThat(((com.flipkart.krystal.keka.rust.ast.Expr.BinaryOp) and.right()).left())
        .isEqualTo(new com.flipkart.krystal.keka.rust.ast.Expr.FloatLiteral("1.5"));
  }

  @Test
  void parsesMutabilityAndBorrowMarkers() {
    var diagnostics = new com.flipkart.krystal.keka.rust.diag.Diagnostics();
    var parsed =
        new com.flipkart.krystal.keka.rust.parse.AstBuilder(diagnostics)
            .buildSource(
                Path.of("borrows.keka"),
                """
                package test;
                vj fill(items: *List<string>; tx: `own Tx): *List<string> {
                  copy: *List<string> = [];
                  r: string = other(items = *copy; plain = copy);
                  mine: `own Tx = tx; copy
                }
                """);
    assertThat(diagnostics.hasErrors()).as(diagnostics.all().toString()).isFalse();
    var vajram = parsed.vajrams().get(0).vajram();
    assertThat(vajram.inputs().get(0).type().mutable()).isTrue();
    assertThat(vajram.inputs().get(1).type().mutable()).isFalse();
    assertThat(vajram.inputs().get(1).annotations())
        .extracting(a -> a.name())
        .containsExactly("own");
    assertThat(vajram.outputType().mutable()).isTrue();
    var dependency = (com.flipkart.krystal.keka.rust.ast.Dependency) vajram.computedFacets().get(1);
    var stats =
        dependency.invocation().resolvers().stream()
            .map(r -> (com.flipkart.krystal.keka.rust.ast.DepInputResolver.Stat) r)
            .toList();
    assertThat(stats.get(0).isMutableBorrow(0)).isTrue();
    assertThat(stats.get(1).isMutableBorrow(0)).isFalse();
    // `mine` is declared before the output logic, so it is a facet.
    var local = (com.flipkart.krystal.keka.rust.ast.Field) vajram.computedFacets().get(2);
    assertThat(local.annotations()).extracting(a -> a.name()).containsExactly("own");
  }

  private static String fill(String template, java.util.Map<String, String> values) {
    String result = template;
    for (var entry : values.entrySet()) {
      result = result.replace("@@" + entry.getKey() + "@@", entry.getValue());
    }
    return result;
  }

  private static com.flipkart.krystal.keka.rust.diag.Diagnostics diagnoseSource(String source) {
    var diagnostics = new com.flipkart.krystal.keka.rust.diag.Diagnostics();
    var parsed =
        new com.flipkart.krystal.keka.rust.parse.AstBuilder(diagnostics)
            .buildSource(Path.of("sites.keka"), source);
    var vajrams =
        com.flipkart.krystal.keka.rust.resolve.MethodDesugarer.desugar(
            parsed.vajrams(), parsed.models(), diagnostics);
    var table =
        com.flipkart.krystal.keka.rust.resolve.SymbolTable.build(
            vajrams, parsed.annotationDefs(), parsed.models(), diagnostics);
    com.flipkart.krystal.keka.rust.resolve.Resolver.validate(vajrams, table, diagnostics);
    return diagnostics;
  }

  @Test
  void rejectsInvalidAnnotationDefinitions() {
    record Case(String definition, String expectedError) {}
    for (Case testCase :
        List.of(
            new Case("`type a(x: string, x: string)", "more than once"),
            new Case("`type a(x: Foo)", "unsupported type 'Foo'"),
            new Case("`type a(x: int32 = \"s\")", "must be a constant of type 'int32'"),
            new Case("`type a(x: int32 = foo)", "must be a constant of type 'int32'"),
            new Case("`target(kinds = [NOWHERE]) `type a()", "Unknown annotation target"),
            new Case("`target(where = [VAJRAM]) `type a()", "takes one parameter"),
            new Case("`type a() `type a()", "Duplicate annotation name 'a'"))) {
      var diagnostics = new com.flipkart.krystal.keka.rust.diag.Diagnostics();
      var parsed =
          new com.flipkart.krystal.keka.rust.parse.AstBuilder(diagnostics)
              .buildSource(
                  Path.of("bad.keka"),
                  "package test;\n" + testCase.definition() + "\nvj v(): void {{ }}\n");
      var table =
          com.flipkart.krystal.keka.rust.resolve.SymbolTable.build(
              parsed.vajrams(), parsed.annotationDefs(), diagnostics);
      com.flipkart.krystal.keka.rust.resolve.Resolver.validate(
          parsed.vajrams(), table, diagnostics);
      assertThat(diagnostics.all().toString())
          .as(testCase.definition())
          .contains(testCase.expectedError());
    }
  }

  private static boolean commandAvailable(String command) {
    try {
      Process process = new ProcessBuilder(command, "--version").start();
      return process.waitFor() == 0;
    } catch (IOException e) {
      return false;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  private static boolean supportsRust2024() {
    try {
      Process process = new ProcessBuilder("rustc", "--version").redirectErrorStream(true).start();
      String version = new String(process.getInputStream().readAllBytes());
      if (process.waitFor() != 0) {
        return false;
      }
      String[] parts = version.split("\\s+");
      String[] numbers = parts.length > 1 ? parts[1].split("\\.") : new String[0];
      return numbers.length >= 2
          && Integer.parseInt(numbers[0]) == 1
          && Integer.parseInt(numbers[1]) >= 85;
    } catch (IOException e) {
      return false;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  private static List<Path> listRsFiles(Path dir) throws IOException {
    try (Stream<Path> paths = Files.walk(dir)) {
      return paths
          .filter(p -> p.toString().endsWith(".rs"))
          .sorted(Comparator.naturalOrder())
          .toList();
    }
  }
}
