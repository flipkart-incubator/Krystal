package com.flipkart.krystal.vajram.ext.sql.vertx.codegen;

import static org.assertj.core.api.Assertions.assertThat;

import com.flipkart.krystal.codegen.common.processors.ModelGenProcessor;
import com.flipkart.krystal.vajram.codegen.processor.VajramModelGenProcessor;
import com.flipkart.krystal.vajram.codegen.processor.VajramWrapperGenProcessor;
import java.io.IOException;
import java.io.StringWriter;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import javax.tools.Diagnostic.Kind;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Verifies the code generated for the filters of {@code @SELECT} traits. Like the real build, each
 * test first runs the MODELS codegen phase and then the FINAL phase. The FINAL phase is a full
 * compilation, so the generated vajrams have to be valid java. The SQL is read by invoking the
 * {@code resolveSql} method of the compiled vajram.
 */
class SelectFilterCodegenTest {

  private static final String HEADER =
      """
      package fixtures;

      import static com.flipkart.krystal.annos.ComputeDelegationMode.SYNC;
      import static com.flipkart.krystal.model.IfAbsent.IfAbsentThen.FAIL;
      import static com.flipkart.krystal.vajram.ext.sql.lang.ORDER.Direction.DESC;

      import com.flipkart.krystal.annos.CallGraphDelegationMode;
      import com.flipkart.krystal.model.*;
      import com.flipkart.krystal.vajram.*;
      import com.flipkart.krystal.vajram.ext.sql.lang.*;
      import com.flipkart.krystal.vajram.ext.sql.lang.operators.comparison.*;
      import com.flipkart.krystal.vajram.ext.sql.lang.operators.logical.*;
      import com.flipkart.krystal.vajram.ext.sql.model.*;
      import java.util.List;

      """;

  /** The generated facet classes use lombok annotations. */
  private static final String LOMBOK_PROCESSOR =
      "lombok.launch.AnnotationProcessorHider$AnnotationProcessor";

  /** Tables, selections and filters shared by all the traits under test. */
  private static final List<String> SHARED_TYPES =
      List.of(
          """
          @ModelRoot
          @Table(name = "users")
          public interface Person extends TableModel {
            @PrimaryKey long id();
            String name();
            @IncomingForeignKey List<Purchase> purchases();
          }
          """,
          """
          @ModelRoot
          @Table(name = "purchases")
          public interface Purchase extends TableModel {
            @PrimaryKey long purchaseId();
            @ForeignKey(toTable = Person.class) long userId();
          }
          """,
          """
          @ModelRoot
          @Selection(from = Person.class)
          public interface PersonInfo extends Model {
            long id();
            String name();
          }
          """,
          """
          @ModelRoot
          @Selection(from = Purchase.class)
          public interface PurchaseInfo extends Model {
            long purchaseId();
          }
          """,
          """
          @ModelRoot
          @Selection(from = Person.class)
          public interface PersonWithPurchases extends Model {
            long id();
            @LIMIT(LIMIT.NO_LIMIT) List<PurchaseInfo> purchases();
          }
          """,
          """
          @ModelRoot
          @WHERE(inTable = Person.class)
          public interface IdFilter extends ColumnPredicate {
            @Column("id") @IsEqualTo long idIs();
          }
          """,
          """
          @ModelRoot
          @WHERE(inTable = Person.class)
          public interface NameFilter extends ColumnPredicate {
            @Column("name") @IsEqualTo String nameIs();
          }
          """,
          """
          @ModelRoot
          public interface IdOrNameFilter extends SqlOrPredicate {
            IdFilter byId();
            NameFilter byName();
          }
          """,
          """
          @ModelRoot
          @WHERE(inTable = Person.class)
          public interface IdAndNameFilter extends ColumnPredicate {
            @Column("id") @IsEqualTo long idIs();
            @Column("name") @IsEqualTo String nameIs();
          }
          """,
          """
          @ModelRoot
          public interface IdAndNameOrNameFilter extends SqlOrPredicate {
            IdAndNameFilter byIdAndName();
            NameFilter byName();
          }
          """,
          """
          @ModelRoot
          public interface NotAFilter extends Model {
            long id();
          }
          """,
          """
          @ModelRoot
          @WHERE(inTable = Person.class)
          public interface EmptyFilter extends ColumnPredicate {}
          """,
          """
          @ModelRoot
          public interface EmptyOrFilter extends SqlOrPredicate {}
          """,
          """
          @ModelRoot
          public interface OrWithEmptyBranch extends SqlOrPredicate {
            IdFilter byId();
            EmptyFilter byNothing();
          }
          """,
          """
          @ModelRoot
          public interface OrWithScalarBranch extends SqlOrPredicate {
            IdFilter byId();
            long scalar();
          }
          """);

  private static final String LEFT_JOIN =
      " LEFT JOIN purchases purchases ON users.id = purchases.userId";

  @TempDir private Path tempDir;

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "@LIMIT(LIMIT.NO_LIMIT)                                  | ''",
        "@ORDER(by = \"name\", direction = DESC) @LIMIT(LIMIT.NO_LIMIT) | ' ORDER BY name DESC'",
        "@LIMIT(5)                                               | ' LIMIT 5'",
        "@ORDER(by = \"name\", direction = DESC) @LIMIT(5) | ' ORDER BY name DESC LIMIT 5'",
      })
  void selectWithoutFilter_hasNoWhereClause(String annotations, String expectedSuffix)
      throws Exception {
    assertThat(generateSql(annotations + " List<PersonInfo>", ""))
        .isEqualTo("SELECT id, name FROM users" + expectedSuffix);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "@LIMIT(LIMIT.NO_LIMIT) | ''",
        "@ORDER(by = \"name\", direction = DESC) @LIMIT(LIMIT.NO_LIMIT) | ' ORDER BY users.name"
            + " DESC'",
      })
  void joinWithoutFilter_hasNoWhereClause(String annotations, String expectedSuffix)
      throws Exception {
    assertThat(generateSql(annotations + " List<PersonWithPurchases>", ""))
        .isEqualTo(
            "SELECT users.id AS users_id, purchases.purchaseId AS purchases_purchaseId FROM users"
                + LEFT_JOIN
                + expectedSuffix);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "@LIMIT(5) | ' LIMIT 5' | ''",
        "@ORDER(by = \"name\", direction = DESC) @LIMIT(5) | ' ORDER BY name DESC LIMIT 5' | '"
            + " ORDER BY users.name DESC'",
      })
  void joinWithLimitWithoutFilter_hasNoWhereClause(
      String annotations, String expectedInnerSuffix, String expectedOuterSuffix) throws Exception {
    assertThat(generateSql(annotations + " List<PersonWithPurchases>", ""))
        .isEqualToNormalizingWhitespace(
            "SELECT users.id AS users_id, purchases.purchaseId AS purchases_purchaseId FROM "
                + "(SELECT * FROM users"
                + expectedInnerSuffix
                + ") users"
                + LEFT_JOIN
                + expectedOuterSuffix);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "IdFilter where();                      | id = $1",
        "IdFilter where(); @IfAbsent(FAIL) NameFilter and(); | id = $1 AND name = $2",
        "IdOrNameFilter where();                | ((id = $1) OR (name = $2))",
        "IdOrNameFilter where(); @IfAbsent(FAIL) NameFilter and();"
            + " | ((id = $1) OR (name = $2)) AND name = $3",
        "NameFilter where(); @IfAbsent(FAIL) IdOrNameFilter and();"
            + " | name = $1 AND ((id = $2) OR (name = $3))",
        "IdOrNameFilter where(); @IfAbsent(FAIL) IdOrNameFilter and();"
            + " | ((id = $1) OR (name = $2)) AND ((id = $3) OR (name = $4))",
        "IdAndNameOrNameFilter where();         | ((id = $1 AND name = $2) OR (name = $3))",
        "IdAndNameOrNameFilter where(); @IfAbsent(FAIL) IdFilter and();"
            + " | ((id = $1 AND name = $2) OR (name = $3)) AND id = $4",
      })
  void selectWithFilter_hasWhereClause(String inputs, String expectedCondition) throws Exception {
    assertThat(generateSql("@LIMIT(5) List<PersonInfo>", "@IfAbsent(FAIL) " + inputs))
        .isEqualTo("SELECT id, name FROM users WHERE " + expectedCondition + " LIMIT 5");
  }

  @Test
  void joinWithOrFilter_groupsQualifiedConditions() throws Exception {
    assertThat(
            generateSql(
                "@LIMIT(LIMIT.NO_LIMIT) List<PersonWithPurchases>",
                "@IfAbsent(FAIL) IdOrNameFilter where(); @IfAbsent(FAIL) NameFilter and();"))
        .isEqualTo(
            "SELECT users.id AS users_id, purchases.purchaseId AS purchases_purchaseId FROM users"
                + LEFT_JOIN
                + " WHERE ((users.id = $1) OR (users.name = $2)) AND users.name = $3");
  }

  @Test
  void joinWithLimitWithOrFilter_groupsConditionsInSubquery() throws Exception {
    assertThat(
            generateSql(
                "@LIMIT(5) List<PersonWithPurchases>",
                "@IfAbsent(FAIL) IdOrNameFilter where(); @IfAbsent(FAIL) NameFilter and();"))
        .isEqualToNormalizingWhitespace(
            "SELECT users.id AS users_id, purchases.purchaseId AS purchases_purchaseId FROM "
                + "(SELECT * FROM users WHERE ((id = $1) OR (name = $2)) AND name = $3 LIMIT 5)"
                + " users"
                + LEFT_JOIN);
  }

  @ParameterizedTest
  @CsvSource({
    "long",
    "String",
    "List<IdFilter>",
    "NotAFilter",
    "EmptyFilter",
    "EmptyOrFilter",
    "OrWithEmptyBranch",
    "OrWithScalarBranch"
  })
  void inputWithoutCondition_isRejected(String inputType) throws Exception {
    assertThat(
            compile("@LIMIT(5) List<PersonInfo>", "@IfAbsent(FAIL) " + inputType + " criteria();"))
        .anyMatch(e -> e.contains("'criteria'") && e.contains("'TestQuery'"));
  }

  @Test
  void inputWithoutCondition_isRejectedEvenWithAnotherValidFilter() throws Exception {
    assertThat(
            compile(
                "@LIMIT(5) List<PersonInfo>",
                "@IfAbsent(FAIL) IdFilter where(); @IfAbsent(FAIL) long criteria();"))
        .anyMatch(e -> e.contains("'criteria'") && e.contains("'TestQuery'"))
        .noneMatch(e -> e.contains("'where'"));
  }

  /** Compiles a trait with the given response type and inputs, and returns its generated SQL. */
  private String generateSql(String responseType, String inputs) throws Exception {
    assertThat(compile(responseType, inputs)).isEmpty();
    try (URLClassLoader classLoader =
        new URLClassLoader(new URL[] {classesDir().toUri().toURL()}, getClass().getClassLoader())) {
      Method resolveSql =
          Arrays.stream(classLoader.loadClass("fixtures.TestQuery_VertxSql").getDeclaredMethods())
              .filter(m -> m.getName().equals("resolveSql"))
              .findFirst()
              .orElseThrow();
      resolveSql.setAccessible(true);
      return (String) resolveSql.invoke(null, new Object[resolveSql.getParameterCount()]);
    }
  }

  /** Returns the compilation errors of both the codegen phases. */
  private List<String> compile(String responseType, String inputs) throws IOException {
    List<JavaFileObject> sources = new ArrayList<>();
    for (String type : SHARED_TYPES) {
      sources.add(new StringSourceFile(HEADER + type));
    }
    sources.add(
        new StringSourceFile(
            HEADER
                + """
                @SQL(dialect = SqlDialect.POSTGRESQL_18)
                @SELECT
                @Trait
                @CallGraphDelegationMode(SYNC)
                public interface TestQuery extends TraitDef<%s> {
                  interface _Inputs { %s }
                }
                """
                    .formatted(responseType, inputs)));

    Path modelsDir = Files.createDirectories(tempDir.resolve("models"));
    List<String> errors =
        new ArrayList<>(
            runCompiler(
                List.of(
                    ModelGenProcessor.class.getName(),
                    VajramModelGenProcessor.class.getName(),
                    VertxSqlAnnoProcessor.class.getName()),
                sources,
                List.of(
                    "-proc:only", "-s", modelsDir.toString(), "-Akrystal.codegen.phase=MODELS")));
    if (!errors.isEmpty()) {
      return errors;
    }

    try (Stream<Path> generated = Files.walk(modelsDir)) {
      for (Path file : generated.filter(f -> f.toString().endsWith(".java")).toList()) {
        sources.add(new StringSourceFile(Files.readString(file)));
      }
    }
    Path wrappersDir = Files.createDirectories(tempDir.resolve("wrappers"));
    Files.createDirectories(classesDir());
    return runCompiler(
        List.of(LOMBOK_PROCESSOR, VajramWrapperGenProcessor.class.getName()),
        sources,
        List.of(
            "-parameters",
            "-d",
            classesDir().toString(),
            "-s",
            wrappersDir.toString(),
            "-Akrystal.codegen.phase=FINAL"));
  }

  private Path classesDir() {
    return tempDir.resolve("classes");
  }

  private List<String> runCompiler(
      List<String> processors, List<JavaFileObject> sources, List<String> phaseOptions) {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    List<String> options =
        new ArrayList<>(
            List.of(
                "-classpath",
                System.getProperty("java.class.path"),
                "-processor",
                String.join(",", processors),
                "-Akrystal.codegen.moduleRootPath=" + tempDir));
    options.addAll(phaseOptions);
    JavaCompiler.CompilationTask task =
        compiler.getTask(new StringWriter(), null, diagnostics, options, null, sources);
    task.call();
    return diagnostics.getDiagnostics().stream()
        .filter(d -> d.getKind() == Kind.ERROR)
        .map(d -> d.getMessage(null))
        .toList();
  }

  private static final class StringSourceFile extends SimpleJavaFileObject {
    private final String content;

    StringSourceFile(String content) {
      super(URI.create("string:///" + pathOf(content)), Kind.SOURCE);
      this.content = content;
    }

    /** Derives the path of the source file from its package and its first top level type. */
    private static String pathOf(String content) {
      String pkg =
          content
              .lines()
              .filter(l -> l.startsWith("package "))
              .findFirst()
              .map(l -> l.substring("package ".length(), l.indexOf(';')).trim())
              .orElseThrow();
      String typeName =
          content
              .lines()
              .filter(l -> l.matches("(public |abstract |final |sealed )*(class|interface) .*"))
              .findFirst()
              .map(l -> l.replaceFirst(".*?(class|interface) (\\w+).*", "$2"))
              .orElseThrow();
      return pkg.replace('.', '/') + "/" + typeName + Kind.SOURCE.extension;
    }

    @Override
    public CharSequence getCharContent(boolean ignoreEncodingErrors) {
      return content;
    }
  }
}
