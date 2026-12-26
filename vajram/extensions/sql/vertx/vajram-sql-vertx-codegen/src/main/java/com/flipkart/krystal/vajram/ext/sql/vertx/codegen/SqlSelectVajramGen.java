package com.flipkart.krystal.vajram.ext.sql.vertx.codegen;

import static com.flipkart.krystal.model.IfAbsent.IfAbsentThen.FAIL;
import static com.flipkart.krystal.vajram.ext.sql.codegen.SelectQueryBuilder.buildJoinSql;
import static com.flipkart.krystal.vajram.ext.sql.codegen.SelectQueryBuilder.buildSimpleSql;
import static com.flipkart.krystal.vajram.ext.sql.lang.LIMIT.NO_LIMIT;
import static com.flipkart.krystal.vajram.ext.sql.vertx.codegen.VertxSqlUtil.varArgsToList;
import static java.util.Objects.requireNonNull;
import static javax.lang.model.element.Modifier.ABSTRACT;
import static javax.lang.model.element.Modifier.PUBLIC;
import static javax.lang.model.element.Modifier.STATIC;

import com.flipkart.krystal.codegen.common.models.CodeGenUtility;
import com.flipkart.krystal.codegen.common.models.Constants;
import com.flipkart.krystal.codegen.common.spi.CodeGenerator;
import com.flipkart.krystal.model.IfAbsent;
import com.flipkart.krystal.vajram.ComputeVajramDef;
import com.flipkart.krystal.vajram.Vajram;
import com.flipkart.krystal.vajram.codegen.common.models.VajramCodeGenUtility;
import com.flipkart.krystal.vajram.codegen.common.models.VajramInfo;
import com.flipkart.krystal.vajram.ext.sql.codegen.SelectQueryBuilder;
import com.flipkart.krystal.vajram.ext.sql.codegen.SqlCodegenUtil;
import com.flipkart.krystal.vajram.ext.sql.codegen.SqlModelParser;
import com.flipkart.krystal.vajram.ext.sql.codegen.SqlQueryModel.JoinRelation;
import com.flipkart.krystal.vajram.ext.sql.codegen.SqlQueryModel.JoinSqlResult;
import com.flipkart.krystal.vajram.ext.sql.codegen.SqlQueryModel.ScalarColumn;
import com.flipkart.krystal.vajram.ext.sql.codegen.SqlQueryModel.SelectionInfo;
import com.flipkart.krystal.vajram.ext.sql.codegen.SqlQueryModel.TraitResultType;
import com.flipkart.krystal.vajram.ext.sql.codegen.SqlQueryModel.WhereColumn;
import com.flipkart.krystal.vajram.ext.sql.codegen.SqlQueryModel.WhereInput;
import com.flipkart.krystal.vajram.ext.sql.codegen.SqlQueryModel.WhereLeaf;
import com.flipkart.krystal.vajram.ext.sql.codegen.syntax.SqlSyntax;
import com.flipkart.krystal.vajram.ext.sql.lang.LIMIT;
import com.flipkart.krystal.vajram.ext.sql.lang.LIMIT.Creator;
import com.flipkart.krystal.vajram.ext.sql.lang.ORDER;
import com.flipkart.krystal.vajram.ext.sql.lang.SqlDialect;
import com.flipkart.krystal.vajram.ext.sql.model.Table;
import com.flipkart.krystal.vajram.ext.sql.vertx.ExecuteVertxSql;
import com.flipkart.krystal.vajram.facets.Dependency;
import com.flipkart.krystal.vajram.facets.Output;
import com.flipkart.krystal.vajram.facets.resolution.Resolve;
import com.palantir.javapoet.AnnotationSpec;
import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.CodeBlock;
import com.palantir.javapoet.JavaFile;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.ParameterizedTypeName;
import com.palantir.javapoet.TypeName;
import com.palantir.javapoet.TypeSpec;
import io.vertx.sqlclient.Pool;
import io.vertx.sqlclient.Row;
import io.vertx.sqlclient.Tuple;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import org.checkerframework.checker.nullness.qual.Nullable;

/**
 * Generates a {@code @Vajram} ComputeVajram for each {@code @SQL @SELECT @Trait} interface.
 *
 * <p>SQL model parsing and query building are delegated to the framework-agnostic {@code
 * vajram-sql-codegen} module ({@link SqlModelParser}, {@link SelectQueryBuilder}). This class
 * handles only the Vert.x-specific JavaPoet code generation.
 */
public class SqlSelectVajramGen implements CodeGenerator {

  private final CodeGenUtility util;
  private final VajramInfo vajramInfo;
  private final SqlModelParser parser;
  private final VajramCodeGenUtility vajramUtil;
  private final VajramInfo executeSqlVajram;
  private final SqlSyntax syntax;
  private final VertxSqlUtil vertxSqlUtil;

  public SqlSelectVajramGen(
      VajramCodeGenUtility vajramUtil,
      VajramInfo vajramInfo,
      SqlModelParser parser,
      SqlDialect sqlDialect) {
    this.util = vajramUtil.codegenUtil();
    this.vajramInfo = vajramInfo;
    this.parser = parser;
    this.vajramUtil = vajramUtil;
    this.executeSqlVajram = vajramUtil.computeVajramInfo(ExecuteVertxSql.class);
    this.syntax = SqlSyntax.forDialect(sqlDialect);
    this.vertxSqlUtil = new VertxSqlUtil(new SqlCodegenUtil(util, sqlDialect), syntax, sqlDialect);
  }

  // ─── Entry point ─────────────────────────────────────────────────────────────

  public void generate() {
    TypeElement sqlTraitElement = vajramInfo.definitionElement();
    String pkg =
        util.processingEnv()
            .getElementUtils()
            .getPackageOf(sqlTraitElement)
            .getQualifiedName()
            .toString();
    String traitName = sqlTraitElement.getSimpleName().toString();
    String vajramName = traitName + VertxSqlUtil.SQL_VAJRAM_SUFFIX;

    VajramInfo vajramInfo = vajramUtil.computeVajramInfo(sqlTraitElement);
    TraitResultType resultType = parseTraitResultType(vajramInfo);

    // Invariant: TraitDef<T> result type must be a @Selection, never a @Table model.
    if (resultType.selectionElement().getAnnotation(Table.class) != null) {
      util.error(
          "[SqlTraitVajramGen] "
              + traitName
              + ": TraitDef<T> result type '"
              + resultType.selectionElement().getSimpleName()
              + "' is annotated with @Table. SELECT traits must return a @Selection, never a"
              + " @Table model. Create a dedicated @Selection interface for this query's result"
              + " shape.",
          sqlTraitElement);
      return;
    }

    SelectionInfo selection = parser.parseSelectionInfo(resultType.selectionElement());
    if (selection == null) {
      util.error(
          "[SqlTraitVajramGen] @Selection(from=...) not found on "
              + resultType.selectionElement().getSimpleName()
              + " (required for "
              + traitName
              + ")",
          sqlTraitElement);
      return;
    }

    // Invariant: every projected column must exist in the underlying table.
    List<String> invalidCols =
        parser.findInvalidSelectionColumns(resultType.selectionElement(), selection.tableElement());
    if (!invalidCols.isEmpty()) {
      util.error(
          "[SqlTraitVajramGen] "
              + traitName
              + ": selection '"
              + resultType.selectionElement().getSimpleName()
              + "' references columns not present in table '"
              + selection.tableName()
              + "': "
              + invalidCols
              + ". Check column names and @Column overrides.",
          sqlTraitElement);
      return;
    }

    String resultPkg =
        util.processingEnv()
            .getElementUtils()
            .getPackageOf(resultType.selectionElement())
            .getQualifiedName()
            .toString();
    String resultName = resultType.selectionElement().getSimpleName().toString();

    List<ExecutableElement> traitInputMethods = findInputMethods(sqlTraitElement);
    List<WhereInput> whereInputs = parser.collectWhereInputs(vajramInfo);

    boolean hasJoins = !selection.joins().isEmpty();

    // Parse ORDER BY / LIMIT from the TraitDef<@LIMIT @ORDER_BY T> type argument
    TypeMirror vajramResponseType =
        vajramInfo.lite().responseType().typeMirror(util.processingEnv());
    List<ORDER> traitOrderBys = parser.parseOrderBys(vajramResponseType);
    LIMIT limit = parser.parseLimit(vajramResponseType);

    // Invariant: List-result traits must declare an explicit @LIMIT on the type argument.
    // Fetching an unbounded list can return excessive data. Use @LIMIT(LIMIT.NO_LIMIT) to
    // explicitly opt out. @LIMIT(1) is not valid on a list trait — use TraitDef<T> instead.
    if (limit == null) {
      if (resultType.isList()) {
        util.error(
            "[SqlTraitVajramGen] "
                + traitName
                + ": returns a List but has no @LIMIT on the type argument. "
                + "Use @LIMIT(N) to cap the number of returned rows or "
                + "@LIMIT(LIMIT.NO_LIMIT) to explicitly fetch all rows.",
            sqlTraitElement);
        limit = Creator.create(1);
      } else {
        limit = Creator.create(NO_LIMIT);
      }
    }

    // Build SQL.
    // For single-result JOIN queries, trait-level ORDER BY/LIMIT are intentionally omitted: a
    // LIMIT 1 at the outer query level would truncate child rows, breaking the grouping in
    // mapResult.
    // For list-result JOIN queries, trait-level ORDER BY/LIMIT are applied to the parent table.
    final CodeBlock.Builder sql = CodeBlock.builder();
    final String parentPkAlias;
    if (hasJoins) {
      JoinSqlResult joinResult =
          buildJoinSql(
              selection,
              whereInputs,
              traitOrderBys,
              limit.value(),
              resultType.isList(),
              VertxSqlUtil.VERTX_SQL_CONFIG);
      sql.add(joinResult.sql());
      parentPkAlias = joinResult.parentPkAlias();
    } else {
      sql.add(
          buildSimpleSql(
              selection, whereInputs, traitOrderBys, limit.value(), VertxSqlUtil.VERTX_SQL_CONFIG));
      parentPkAlias = null;
    }

    ClassName traitClass = ClassName.get(pkg, traitName);
    ClassName facClass = ClassName.get(pkg, vajramName + "_Fac");

    TypeName vajramResultTypeName;
    if (resultType.isList()) {
      vajramResultTypeName =
          ParameterizedTypeName.get(
              ClassName.get(List.class), ClassName.get(resultPkg, resultName));
    } else {
      vajramResultTypeName = ClassName.get(resultPkg, resultName);
    }

    TypeSpec vajramSpec =
        util.classBuilder(vajramName, traitClass.canonicalName())
            .addModifiers(PUBLIC, ABSTRACT)
            .addAnnotation(Vajram.class)
            .superclass(
                ParameterizedTypeName.get(
                    ClassName.get(ComputeVajramDef.class), vajramResultTypeName))
            .addSuperinterface(traitClass)
            .addType(buildInputsInterface(traitInputMethods))
            .addType(buildInternalFacetsInterface())
            .addMethod(buildResolveSqlMethod(facClass, sql.build(), traitInputMethods))
            .addMethod(buildResolveParamsMethod(facClass, whereInputs, traitInputMethods))
            .addMethod(buildResolvePoolMethod(facClass))
            .addMethod(
                buildMapResultMethod(
                    resultType,
                    selection,
                    resultPkg,
                    resultName,
                    vajramResultTypeName,
                    vajramName,
                    parentPkAlias))
            .build();
    ClassName vajramClassName = ClassName.get(pkg, vajramName);

    JavaFile javaFile = JavaFile.builder(pkg, vajramSpec).build();
    util.generateSourceFile(vajramClassName.canonicalName(), javaFile, sqlTraitElement);
    util.note("Generated " + pkg + "." + vajramName);
  }

  private TraitResultType parseTraitResultType(VajramInfo vajramInfoLite) {
    DeclaredType responseType =
        (DeclaredType) vajramInfoLite.lite().responseType().typeMirror(util.processingEnv());
    TypeElement responseTypeElem =
        requireNonNull((TypeElement) util.processingEnv().getTypeUtils().asElement(responseType));
    boolean isList = false;
    if (responseTypeElem.getQualifiedName().contentEquals(List.class.getCanonicalName())) {
      isList = true;
      responseType = (DeclaredType) responseType.getTypeArguments().get(0);
      responseTypeElem =
          requireNonNull((TypeElement) util.processingEnv().getTypeUtils().asElement(responseType));
    }
    return new TraitResultType(responseTypeElem, isList);
  }

  // ─── _Inputs / _InternalFacets ────────────────────────────────────────────────

  private List<ExecutableElement> findInputMethods(TypeElement traitElement) {
    for (TypeElement nested : ElementFilter.typesIn(traitElement.getEnclosedElements())) {
      if (nested.getSimpleName().contentEquals("_Inputs")) {
        return ElementFilter.methodsIn(nested.getEnclosedElements());
      }
    }
    return List.of();
  }

  private TypeSpec buildInputsInterface(List<ExecutableElement> traitInputMethods) {
    TypeSpec.Builder inputs = TypeSpec.interfaceBuilder("_Inputs").addModifiers(STATIC);
    AnnotationSpec ifAbsentFail =
        AnnotationSpec.builder(IfAbsent.class)
            .addMember("value", "$T.$L", FAIL.getDeclaringClass(), "FAIL")
            .build();
    for (ExecutableElement method : traitInputMethods) {
      inputs.addMethod(
          MethodSpec.methodBuilder(method.getSimpleName().toString())
              .addModifiers(PUBLIC, ABSTRACT)
              .addAnnotation(ifAbsentFail)
              .returns(TypeName.get(method.getReturnType()))
              .build());
    }
    return inputs.build();
  }

  private TypeSpec buildInternalFacetsInterface() {
    AnnotationSpec ifAbsentFail =
        AnnotationSpec.builder(IfAbsent.class)
            .addMember("value", "$T.$L", FAIL.getDeclaringClass(), "FAIL")
            .build();
    MethodSpec poolField =
        MethodSpec.methodBuilder(VertxSqlUtil.VERTX_SQL_POOL_FACET)
            .returns(ClassName.get(Pool.class))
            .addModifiers(PUBLIC, ABSTRACT)
            .addAnnotation(ifAbsentFail)
            .addAnnotation(Inject.class)
            .addAnnotation(
                AnnotationSpec.builder(Named.class)
                    .addMember("value", "$S", VertxSqlUtil.VERTX_SQL_POOL_FACET)
                    .build())
            .build();
    MethodSpec sqlResultField =
        MethodSpec.methodBuilder(VertxSqlUtil.SQL_RESULT_FACET)
            .returns(VertxSqlUtil.ROW_SET_OF_ROW)
            .addModifiers(PUBLIC, ABSTRACT)
            .addAnnotation(ifAbsentFail)
            .addAnnotation(
                AnnotationSpec.builder(Dependency.class)
                    .addMember("onVajram", "$T.class", ExecuteVertxSql.class)
                    .build())
            .build();
    TypeSpec.Builder builder =
        TypeSpec.interfaceBuilder("_InternalFacets")
            .addModifiers(STATIC)
            .addMethod(poolField)
            .addMethod(sqlResultField);

    return builder.build();
  }

  // ─── @Resolve methods ────────────────────────────────────────────────────────

  private MethodSpec buildResolveSqlMethod(
      ClassName facClass, CodeBlock sql, List<ExecutableElement> traitInputMethods) {

    MethodSpec.Builder method =
        MethodSpec.methodBuilder("resolveSql")
            .addModifiers(STATIC)
            .addAnnotation(
                AnnotationSpec.builder(Resolve.class)
                    .addMember("dep", "$T.$L", facClass, VertxSqlUtil.SQL_RESULT_FACET + "_n")
                    .addMember("depInputs", "$T.$L", getExecuteVertxSqlReq(), "sql_n")
                    .build())
            .returns(String.class);

    for (ExecutableElement input : traitInputMethods) {
      method.addParameter(TypeName.get(input.getReturnType()), input.getSimpleName().toString());
    }

    method.addStatement("return $L", sql);
    return method.build();
  }

  private TypeName getExecuteVertxSqlReq() {
    return executeSqlVajram.lite().requestInterfaceTypeName();
  }

  private MethodSpec buildResolveParamsMethod(
      ClassName facClass, List<WhereInput> whereInputs, List<ExecutableElement> traitInputMethods) {
    MethodSpec.Builder method =
        MethodSpec.methodBuilder("resolveParams")
            .addModifiers(STATIC)
            .addAnnotation(
                AnnotationSpec.builder(Resolve.class)
                    .addMember("dep", "$T.$L", facClass, VertxSqlUtil.SQL_RESULT_FACET + "_n")
                    .addMember("depInputs", "$T.$L", getExecuteVertxSqlReq(), "params_n")
                    .build())
            .returns(ClassName.get(Tuple.class));
    for (ExecutableElement input : traitInputMethods) {
      method.addParameter(TypeName.get(input.getReturnType()), input.getSimpleName().toString());
    }
    List<CodeBlock> args = new ArrayList<>();
    List<CodeBlock> addParamStatements = new ArrayList<>();
    boolean hasDynamicParamCount = false;
    for (WhereInput wi : whereInputs) {
      for (WhereLeaf leaf : wi.leaves()) {
        for (WhereColumn col : leaf.columns()) {
          CodeBlock accessor = col.operator().getJavaParamAccessor(leaf, col);
          args.add(accessor);
          if (col.operator().hasDynamicParamCount()) {
            hasDynamicParamCount = true;
            addParamStatements.add(CodeBlock.of("_params.addAll($L);", accessor));
          } else {
            addParamStatements.add(CodeBlock.of("_params.add($L);", accessor));
          }
        }
      }
    }
    if (hasDynamicParamCount) {
      method.addCode(
          """
          $T<$T> _params = new $T<>();
          $L
          return $T.from(_params);
          """,
          List.class,
          Object.class,
          ArrayList.class,
          CodeBlock.join(addParamStatements, "\n"),
          Tuple.class);
    } else {
      method.addStatement("return $T.from($L)", ClassName.get(Tuple.class), varArgsToList(args));
    }
    return method.build();
  }

  private MethodSpec buildResolvePoolMethod(ClassName facClass) {
    return MethodSpec.methodBuilder("resolvePool")
        .addModifiers(STATIC)
        .addAnnotation(
            AnnotationSpec.builder(Resolve.class)
                .addMember("dep", "$T.$L", facClass, VertxSqlUtil.SQL_RESULT_FACET + "_n")
                .addMember("depInputs", "$T.$L", getExecuteVertxSqlReq(), "pool_n")
                .build())
        .addParameter(ClassName.get(Pool.class), VertxSqlUtil.VERTX_SQL_POOL_FACET)
        .returns(ClassName.get(Pool.class))
        .addStatement("return $L", VertxSqlUtil.VERTX_SQL_POOL_FACET)
        .build();
  }

  // ─── @Output mapResult ────────────────────────────────────────────────────────

  private MethodSpec buildMapResultMethod(
      TraitResultType resultType,
      SelectionInfo selection,
      String resultPkg,
      String resultName,
      TypeName outputReturnTypeName,
      String vajramName,
      @Nullable String parentPkAlias) {

    if (!selection.joins().isEmpty()) {
      if (resultType.isList()) {
        return buildListJoinMapResultMethod(
            selection, resultPkg, resultName, outputReturnTypeName, parentPkAlias);
      } else {
        return buildJoinMapResultMethod(
            selection, resultPkg, resultName, vajramName, parentPkAlias);
      }
    } else if (resultType.isList()) {
      return buildListMapResultMethod(selection, resultPkg, resultName, outputReturnTypeName);
    } else {
      return buildSingleMapResultMethod(selection, resultPkg, resultName);
    }
  }

  /** Maps the first row to the result type; returns {@code null} when the result set is empty. */
  private MethodSpec buildSingleMapResultMethod(
      SelectionInfo proj, String resultPkg, String resultName) {
    ClassName resultImmutPojo = ClassName.get(resultPkg, resultName + Constants.IMMUT_POJO_SUFFIX);

    MethodSpec.Builder method =
        MethodSpec.methodBuilder("mapResult")
            .addModifiers(STATIC)
            .addAnnotation(Output.class)
            .addAnnotation(Nullable.class)
            .returns(ClassName.get(resultPkg, resultName))
            .addParameter(VertxSqlUtil.ROW_SET_OF_ROW, VertxSqlUtil.SQL_RESULT_FACET);

    method.addStatement(
        "$T<$T> _it = $L.iterator()",
        java.util.Iterator.class,
        Row.class,
        VertxSqlUtil.SQL_RESULT_FACET);
    method.beginControlFlow("if (!_it.hasNext())");
    method.addStatement("return null");
    method.endControlFlow();
    method.addStatement("$T _row = _it.next()", Row.class);

    CodeBlock.Builder chain = CodeBlock.builder().add("return $T._builder()", resultImmutPojo);
    for (ScalarColumn col : proj.scalars()) {
      chain.add(vertxSqlUtil.readColumnAndSetValue(col, col.methodName()));
    }
    chain.add("\n    ._build()");
    method.addStatement(chain.build());

    return method.build();
  }

  /** Maps all rows to a {@code List<result>}. */
  private MethodSpec buildListMapResultMethod(
      SelectionInfo proj, String resultPkg, String resultName, TypeName outputReturnTypeName) {
    ClassName resultImmutPojo = ClassName.get(resultPkg, resultName + Constants.IMMUT_POJO_SUFFIX);
    ClassName resultClass = ClassName.get(resultPkg, resultName);

    MethodSpec.Builder method =
        MethodSpec.methodBuilder("mapResult")
            .addModifiers(STATIC)
            .addAnnotation(Output.class)
            .returns(outputReturnTypeName)
            .addParameter(VertxSqlUtil.ROW_SET_OF_ROW, VertxSqlUtil.SQL_RESULT_FACET);

    method.addStatement("$T<$T> _result = new $T<>()", List.class, resultClass, ArrayList.class);
    method.beginControlFlow("for ($T _row : $L)", Row.class, VertxSqlUtil.SQL_RESULT_FACET);

    CodeBlock.Builder chain = CodeBlock.builder().add("_result.add($T._builder()", resultImmutPojo);
    for (ScalarColumn col : proj.scalars()) {
      chain.add(vertxSqlUtil.readColumnAndSetValue(col, col.methodName()));
    }
    chain.add("\n    ._build())");
    method.addStatement(chain.build());

    method.endControlFlow();
    method.addStatement("return _result");
    return method.build();
  }

  /**
   * Maps a LEFT JOIN result set to a {@code List<T>}: multiple parent records, each with their
   * grouped child lists.
   *
   * <p>The parent PK column (via {@code parentPkAlias}) is used as the grouping key. For simple
   * joins (no nested joins on the child selection), each child row is accumulated into a {@link
   * List} keyed by the parent PK. For nested joins (child has its own {@code List<Selection>}
   * methods), a {@link LinkedHashMap} is used to deduplicate level-1 child rows, with separate
   * accumulators per parent for each level-2 join.
   */
  private MethodSpec buildListJoinMapResultMethod(
      SelectionInfo selection,
      String resultPkg,
      String resultName,
      TypeName outputReturnTypeName,
      @Nullable String parentPkAlias) {
    ClassName resultImmutPojo = ClassName.get(resultPkg, resultName + Constants.IMMUT_POJO_SUFFIX);
    ClassName resultClass = ClassName.get(resultPkg, resultName);
    ClassName builderClass =
        ClassName.get(resultPkg, resultName + Constants.IMMUT_POJO_SUFFIX, "Builder");

    MethodSpec.Builder method =
        MethodSpec.methodBuilder("mapResult")
            .addModifiers(STATIC)
            .addAnnotation(Output.class)
            .returns(outputReturnTypeName)
            .addParameter(VertxSqlUtil.ROW_SET_OF_ROW, VertxSqlUtil.SQL_RESULT_FACET);

    // Pre-loop: LinkedHashMap<Object, Builder> for parent rows, keyed by parent PK
    method.addStatement(
        "$T<$T, $T> _parentBuilders = new $T<>()",
        LinkedHashMap.class,
        Object.class,
        builderClass,
        LinkedHashMap.class);

    // Pre-loop: one accumulator map per join
    for (JoinRelation join : selection.joins()) {
      String joinSelectionPkg = projPkg(join);
      String joinSelectionName = join.childSelectionElement().getSimpleName().toString();
      ClassName joinClass = ClassName.get(joinSelectionPkg, joinSelectionName);
      ClassName joinBuilderClass =
          ClassName.get(
              joinSelectionPkg, joinSelectionName + Constants.IMMUT_POJO_SUFFIX, "Builder");

      if (join.nestedJoins().isEmpty()) {
        // Simple: LinkedHashMap<Object, List<JoinType>> — outer key = parent PK
        method.addStatement(
            "$T<$T, $T<$T>> _$L = new $T<>()",
            LinkedHashMap.class,
            Object.class,
            List.class,
            joinClass,
            join.methodName(),
            LinkedHashMap.class);
      } else {
        // Nested: outer key = parent PK, inner key = join PK
        method.addStatement(
            "$T<$T, $T<$T, $T>> _$LBuilders = new $T<>()",
            LinkedHashMap.class,
            Object.class,
            LinkedHashMap.class,
            Object.class,
            joinBuilderClass,
            join.methodName(),
            LinkedHashMap.class);
        for (JoinRelation nested : join.nestedJoins()) {
          String nestedProjPkg = projPkg(nested);
          String nestedProjName = nested.childSelectionElement().getSimpleName().toString();
          ClassName nestedClass = ClassName.get(nestedProjPkg, nestedProjName);
          // LinkedHashMap<Object, LinkedHashMap<Object, List<NestedType>>>
          method.addStatement(
              "$T<$T, $T<$T, $T<$T>>> _$L_$L = new $T<>()",
              LinkedHashMap.class,
              Object.class,
              LinkedHashMap.class,
              Object.class,
              List.class,
              nestedClass,
              join.methodName(),
              nested.methodName(),
              LinkedHashMap.class);
        }
      }
    }

    method.beginControlFlow("for ($T _row : $L)", Row.class, VertxSqlUtil.SQL_RESULT_FACET);

    if (parentPkAlias != null) {
      // Parent key
      method.addStatement(
          "$T _parentKey = _row.getValue($S)",
          Object.class,
          syntax.columnNameInResult(parentPkAlias));

      // Init parent entry on first encounter
      method.beginControlFlow(
          "if (_parentKey != null && !_parentBuilders.containsKey(_parentKey))");
      CodeBlock.Builder parentChain =
          CodeBlock.builder().add("_parentBuilders.put(_parentKey, $T._builder()", resultImmutPojo);
      for (ScalarColumn col : selection.scalars()) {
        String alias = selection.tableName() + "_" + col.methodName();
        parentChain.add(vertxSqlUtil.readColumnAndSetValue(col, alias));
      }
      parentChain.add(")");
      method.addStatement(parentChain.build());
      // Initialize child accumulators for this new parent
      for (JoinRelation join : selection.joins()) {
        if (join.nestedJoins().isEmpty()) {
          method.addStatement(
              "_$L.put(_parentKey, new $T<>())", join.methodName(), ArrayList.class);
        } else {
          method.addStatement(
              "_$LBuilders.put(_parentKey, new $T<>())", join.methodName(), LinkedHashMap.class);
          for (JoinRelation nested : join.nestedJoins()) {
            method.addStatement(
                "_$L_$L.put(_parentKey, new $T<>())",
                join.methodName(),
                nested.methodName(),
                LinkedHashMap.class);
          }
        }
      }
      method.endControlFlow();
    }

    // Accumulate child rows
    for (JoinRelation join : selection.joins()) {
      String joinProjPkg = projPkg(join);
      String joinProjName = join.childSelectionElement().getSimpleName().toString();
      ClassName joinImmutPojo =
          ClassName.get(joinProjPkg, joinProjName + Constants.IMMUT_POJO_SUFFIX);

      if (join.nestedJoins().isEmpty()) {
        String sentinelMethodName = findSentinelMethodName(join);
        if (sentinelMethodName == null) {
          return method.build();
        }
        String sentinelAlias = join.methodName() + "_" + sentinelMethodName;
        method.beginControlFlow(
            "if (_parentKey != null && _row.getValue($S) != null)",
            syntax.columnNameInResult(sentinelAlias));
        CodeBlock.Builder childChain =
            CodeBlock.builder()
                .add("_$L.get(_parentKey).add($T._builder()", join.methodName(), joinImmutPojo);
        for (ScalarColumn col : join.columns()) {
          String alias = join.methodName() + "_" + col.methodName();
          childChain.add(vertxSqlUtil.readColumnAndSetValue(col, alias));
        }
        childChain.add("\n    ._build())");
        method.addStatement(childChain.build());
        method.endControlFlow();
      } else {
        // Nested: key on level-1 join PK, accumulate level-2 rows
        String childPkMethodName = findDedupeKeyMethodName(join);
        if (childPkMethodName == null) {
          return method.build();
        }
        String childPkAlias = join.methodName() + "_" + childPkMethodName;
        method.addStatement(
            "$T _$LKey = _row.getValue($S)",
            Object.class,
            join.methodName(),
            syntax.columnNameInResult(childPkAlias));
        method.beginControlFlow(
            "if (_parentKey != null && _$LKey != null"
                + " && !_$LBuilders.get(_parentKey).containsKey(_$LKey))",
            join.methodName(),
            join.methodName(),
            join.methodName());
        CodeBlock.Builder l1Chain =
            CodeBlock.builder()
                .add(
                    "_$LBuilders.get(_parentKey).put(_$LKey, $T._builder()",
                    join.methodName(),
                    join.methodName(),
                    joinImmutPojo);
        for (ScalarColumn col : join.columns()) {
          String alias = join.methodName() + "_" + col.methodName();
          l1Chain.add(vertxSqlUtil.readColumnAndSetValue(col, alias));
        }
        l1Chain.add(")");
        method.addStatement(l1Chain.build());
        for (JoinRelation nested : join.nestedJoins()) {
          method.addStatement(
              "_$L_$L.get(_parentKey).put(_$LKey, new $T<>())",
              join.methodName(),
              nested.methodName(),
              join.methodName(),
              ArrayList.class);
        }
        method.endControlFlow();
        // Level-2 accumulation
        for (JoinRelation nested : join.nestedJoins()) {
          String nestedProjPkg = projPkg(nested);
          String nestedProjName = nested.childSelectionElement().getSimpleName().toString();
          ClassName nestedImmutPojo =
              ClassName.get(nestedProjPkg, nestedProjName + Constants.IMMUT_POJO_SUFFIX);
          String nestedSentinelMethodName = findSentinelMethodName(nested);
          if (nestedSentinelMethodName == null) {
            return method.build();
          }
          String nestedSentinelAlias = nested.methodName() + "_" + nestedSentinelMethodName;
          method.beginControlFlow(
              "if (_parentKey != null && _$LKey != null && _row.getValue($S) != null)",
              join.methodName(),
              syntax.columnNameInResult(nestedSentinelAlias));
          CodeBlock.Builder l2Chain =
              CodeBlock.builder()
                  .add(
                      "_$L_$L.get(_parentKey).get(_$LKey).add($T._builder()",
                      join.methodName(),
                      nested.methodName(),
                      join.methodName(),
                      nestedImmutPojo);
          for (ScalarColumn col : nested.columns()) {
            String alias = nested.methodName() + "_" + col.methodName();
            l2Chain.add(vertxSqlUtil.readColumnAndSetValue(col, alias));
          }
          l2Chain.add("\n    ._build())");
          method.addStatement(l2Chain.build());
          method.endControlFlow();
        }
      }
    }

    method.endControlFlow(); // for loop

    // Post-loop: assemble List<T> from the parent builder map
    method.addStatement("$T<$T> _result = new $T<>()", List.class, resultClass, ArrayList.class);
    method.beginControlFlow("for ($T _key : _parentBuilders.keySet())", Object.class);

    // For nested joins, build the intermediate List<JoinType> first
    for (JoinRelation join : selection.joins()) {
      if (!join.nestedJoins().isEmpty()) {
        String joinProjPkg = projPkg(join);
        String joinProjName = join.childSelectionElement().getSimpleName().toString();
        ClassName joinClass = ClassName.get(joinProjPkg, joinProjName);
        method.addStatement(
            "$T<$T> _$L = new $T<>()", List.class, joinClass, join.methodName(), ArrayList.class);
        method.beginControlFlow(
            "for ($T _joinKey : _$LBuilders.get(_key).keySet())", Object.class, join.methodName());
        CodeBlock.Builder assembleJoinChain =
            CodeBlock.builder()
                .add(
                    "_$L.add(_$LBuilders.get(_key).get(_joinKey)",
                    join.methodName(),
                    join.methodName());
        for (JoinRelation nested : join.nestedJoins()) {
          assembleJoinChain.add(
              "\n    .$L(_$L_$L.get(_key).get(_joinKey))",
              nested.methodName(),
              join.methodName(),
              nested.methodName());
        }
        assembleJoinChain.add("\n    ._build())");
        method.addStatement(assembleJoinChain.build());
        method.endControlFlow();
      }
    }

    // Build and add the parent
    CodeBlock.Builder finalChain = CodeBlock.builder().add("_result.add(_parentBuilders.get(_key)");
    for (JoinRelation join : selection.joins()) {
      if (join.nestedJoins().isEmpty()) {
        finalChain.add("\n    .$L(_$L.get(_key))", join.methodName(), join.methodName());
      } else {
        finalChain.add("\n    .$L(_$L)", join.methodName(), join.methodName());
      }
    }
    finalChain.add("\n    ._build())");
    method.addStatement(finalChain.build());

    method.endControlFlow(); // for _key loop
    method.addStatement("return _result");

    return method.build();
  }

  /**
   * Maps a LEFT JOIN result set: one parent record with grouped child lists.
   *
   * <p>For level-1 joins with no nested joins, child rows are accumulated into a {@link List}. For
   * level-1 joins that themselves contain nested joins (multi-level), a {@link LinkedHashMap} is
   * used to deduplicate level-1 rows by their PK, with separate accumulators for each level-2 join.
   *
   * <p>Validation: if any row carries a different parent PK value than the first row, an {@link
   * IllegalStateException} is thrown. This catches cases where a buggy WHERE clause returns rows
   * for multiple parent entities.
   */
  private MethodSpec buildJoinMapResultMethod(
      SelectionInfo proj,
      String resultPkg,
      String resultName,
      String vajramName,
      @Nullable String parentPkAlias) {
    ClassName resultImmutPojo = ClassName.get(resultPkg, resultName + Constants.IMMUT_POJO_SUFFIX);
    ClassName builderClass =
        ClassName.get(resultPkg, resultName + Constants.IMMUT_POJO_SUFFIX, "Builder");

    MethodSpec.Builder method =
        MethodSpec.methodBuilder("mapResult")
            .addModifiers(STATIC)
            .addAnnotation(Output.class)
            .addAnnotation(Nullable.class)
            .returns(ClassName.get(resultPkg, resultName))
            .addParameter(VertxSqlUtil.ROW_SET_OF_ROW, VertxSqlUtil.SQL_RESULT_FACET);

    method.addStatement("$T _parent = null", builderClass);

    if (parentPkAlias != null) {
      method.addStatement("$T _parentKey = null", Object.class);
    }

    // Pre-loop declarations for each JOIN
    for (JoinRelation join : proj.joins()) {
      String joinProjPkg = projPkg(join);
      String joinProjName = join.childSelectionElement().getSimpleName().toString();
      ClassName joinClass = ClassName.get(joinProjPkg, joinProjName);
      ClassName joinBuilderClass =
          ClassName.get(joinProjPkg, joinProjName + Constants.IMMUT_POJO_SUFFIX, "Builder");

      if (join.nestedJoins().isEmpty()) {
        // Simple: accumulate into a List
        method.addStatement(
            "$T<$T> _$L = new $T<>()", List.class, joinClass, join.methodName(), ArrayList.class);
      } else {
        // Nested: deduplicate level-1 rows by PK key into a LinkedHashMap<Object, Builder>
        method.addStatement(
            "$T<$T, $T> _$LBuilders = new $T<>()",
            LinkedHashMap.class,
            Object.class,
            joinBuilderClass,
            join.methodName(),
            LinkedHashMap.class);
        // One List accumulator per level-2 nested join, keyed by the level-1 PK
        for (JoinRelation nested : join.nestedJoins()) {
          String nestedProjPkg = projPkg(nested);
          String nestedProjName = nested.childSelectionElement().getSimpleName().toString();
          ClassName nestedClass = ClassName.get(nestedProjPkg, nestedProjName);
          method.addStatement(
              "$T<$T, $T<$T>> _$L_$L = new $T<>()",
              LinkedHashMap.class,
              Object.class,
              List.class,
              nestedClass,
              join.methodName(),
              nested.methodName(),
              LinkedHashMap.class);
        }
      }
    }

    method.beginControlFlow("for ($T _row : $L)", Row.class, VertxSqlUtil.SQL_RESULT_FACET);

    // Parent initialisation / identity validation
    if (parentPkAlias != null) {
      method.addStatement(
          "$T _rowKey = _row.getValue($S)", Object.class, syntax.columnNameInResult(parentPkAlias));
      method.beginControlFlow("if (_parent == null)");
      method.addStatement("_parentKey = _rowKey");
    } else {
      method.beginControlFlow("if (_parent == null)");
    }

    CodeBlock.Builder parentChain =
        CodeBlock.builder().add("_parent = $T._builder()", resultImmutPojo);
    for (ScalarColumn col : proj.scalars()) {
      String alias = proj.tableName() + "_" + col.methodName();
      parentChain.add(vertxSqlUtil.readColumnAndSetValue(col, alias));
    }
    method.addStatement(parentChain.build());

    if (parentPkAlias != null) {
      method.nextControlFlow("else if (!$T.equals(_parentKey, _rowKey))", Objects.class);
      method.addStatement(
          "throw new $T($S + _parentKey + $S + _rowKey + $S)",
          IllegalStateException.class,
          vajramName
              + ".mapResult: WHERE clause returned multiple parent rows (table='"
              + proj.tableName()
              + "'). Expected single entity with "
              + proj.tableName()
              + "."
              + proj.parentPkColumn()
              + "=",
          " but encountered " + proj.tableName() + "." + proj.parentPkColumn() + "=",
          ". Ensure your WHERE clause inputs uniquely identify one parent row.");
    }

    method.endControlFlow(); // if (_parent == null)

    // Append child rows for each JOIN
    for (JoinRelation join : proj.joins()) {
      String joinProjPkg = projPkg(join);
      String joinProjName = join.childSelectionElement().getSimpleName().toString();
      ClassName joinImmutPojo =
          ClassName.get(joinProjPkg, joinProjName + Constants.IMMUT_POJO_SUFFIX);

      if (join.nestedJoins().isEmpty()) {
        // Simple: sentinel-null-check then append to list
        String sentinelMethodName = findSentinelMethodName(join);
        if (sentinelMethodName == null) {
          return method.build();
        }
        String sentinelAlias = join.methodName() + "_" + sentinelMethodName;
        method.beginControlFlow(
            "if (_row.getValue($S) != null)", syntax.columnNameInResult(sentinelAlias));
        CodeBlock.Builder childChain =
            CodeBlock.builder().add("_$L.add($T._builder()", join.methodName(), joinImmutPojo);
        for (ScalarColumn col : join.columns()) {
          String alias = join.methodName() + "_" + col.methodName();
          childChain.add(vertxSqlUtil.readColumnAndSetValue(col, alias));
        }
        childChain.add("\n    ._build())");
        method.addStatement(childChain.build());
        method.endControlFlow();
      } else {
        // Nested: deduplicate level-1 by PK, accumulate level-2 into separate lists
        String childPkMethodName = findDedupeKeyMethodName(join);
        if (childPkMethodName == null) {
          return method.build();
        }
        String childPkAlias = join.methodName() + "_" + childPkMethodName;
        method.addStatement(
            "$T _$LKey = _row.getValue($S)",
            Object.class,
            join.methodName(),
            syntax.columnNameInResult(childPkAlias));
        method.beginControlFlow(
            "if (_$LKey != null && !_$LBuilders.containsKey(_$LKey))",
            join.methodName(),
            join.methodName(),
            join.methodName());
        // Build and store level-1 entry
        CodeBlock.Builder l1Chain =
            CodeBlock.builder()
                .add(
                    "_$LBuilders.put(_$LKey, $T._builder()",
                    join.methodName(),
                    join.methodName(),
                    joinImmutPojo);
        for (ScalarColumn col : join.columns()) {
          String alias = join.methodName() + "_" + col.methodName();
          l1Chain.add(vertxSqlUtil.readColumnAndSetValue(col, alias));
        }
        l1Chain.add(")");
        method.addStatement(l1Chain.build());
        // Initialise empty accumulators for each nested join
        for (JoinRelation nested : join.nestedJoins()) {
          method.addStatement(
              "_$L_$L.put(_$LKey, new $T<>())",
              join.methodName(),
              nested.methodName(),
              join.methodName(),
              ArrayList.class);
        }
        method.endControlFlow();

        // Level-2: accumulate grandchild rows
        for (JoinRelation nested : join.nestedJoins()) {
          String nestedProjPkg = projPkg(nested);
          String nestedProjName = nested.childSelectionElement().getSimpleName().toString();
          ClassName nestedImmutPojo =
              ClassName.get(nestedProjPkg, nestedProjName + Constants.IMMUT_POJO_SUFFIX);
          String nestedSentinelMethodName = findSentinelMethodName(nested);
          if (nestedSentinelMethodName == null) {
            return method.build();
          }
          String nestedSentinelAlias = nested.methodName() + "_" + nestedSentinelMethodName;
          method.beginControlFlow(
              "if (_$LKey != null && _row.getValue($S) != null)",
              join.methodName(),
              syntax.columnNameInResult(nestedSentinelAlias));
          CodeBlock.Builder l2Chain =
              CodeBlock.builder()
                  .add(
                      "_$L_$L.get(_$LKey).add($T._builder()",
                      join.methodName(),
                      nested.methodName(),
                      join.methodName(),
                      nestedImmutPojo);
          for (ScalarColumn col : nested.columns()) {
            String alias = nested.methodName() + "_" + col.methodName();
            l2Chain.add(vertxSqlUtil.readColumnAndSetValue(col, alias));
          }
          l2Chain.add("\n    ._build())");
          method.addStatement(l2Chain.build());
          method.endControlFlow();
        }
      }
    }

    method.endControlFlow(); // for loop

    method.beginControlFlow("if (_parent == null)");
    method.addStatement("return null");
    method.endControlFlow();

    // Post-loop: assemble LinkedHashMap-based joins into lists, then build and return parent
    for (JoinRelation join : proj.joins()) {
      if (!join.nestedJoins().isEmpty()) {
        String joinProjPkg = projPkg(join);
        String joinProjName = join.childSelectionElement().getSimpleName().toString();
        ClassName joinClass = ClassName.get(joinProjPkg, joinProjName);
        // Build List<JoinType> from the dedup map
        method.addStatement(
            "$T<$T> _$L = new $T<>()", List.class, joinClass, join.methodName(), ArrayList.class);
        method.beginControlFlow(
            "for ($T _key$L : _$LBuilders.keySet())",
            Object.class,
            join.methodName(),
            join.methodName());
        CodeBlock.Builder assembleChain =
            CodeBlock.builder()
                .add(
                    "_$L.add(_$LBuilders.get(_key$L)",
                    join.methodName(),
                    join.methodName(),
                    join.methodName());
        for (JoinRelation nested : join.nestedJoins()) {
          assembleChain.add(
              "\n    .$L(_$L_$L.get(_key$L))",
              nested.methodName(),
              join.methodName(),
              nested.methodName(),
              join.methodName());
        }
        assembleChain.add("\n    ._build())");
        method.addStatement(assembleChain.build());
        method.endControlFlow();
      }
    }

    CodeBlock.Builder finalChain = CodeBlock.builder().add("return _parent");
    for (JoinRelation join : proj.joins()) {
      finalChain.add(".$L(_$L)", join.methodName(), join.methodName());
    }
    finalChain.add("._build()");
    method.addStatement(finalChain.build());

    return method.build();
  }

  /**
   * Returns the selection {@code methodName} (SQL alias suffix) that can be used as a null-sentinel
   * to detect absent LEFT JOIN rows.
   *
   * <p>The sentinel must be a column that is guaranteed non-null whenever a real child row is
   * present. Priority:
   *
   * <ol>
   *   <li>The child primary-key column — non-null IFF a row exists.
   *   <li>The child foreign-key column ({@code childJoinColumn}) — non-null IFF a row exists
   *       because the SQL {@code ON} clause is defined on it.
   * </ol>
   *
   * <p>If neither is projected, a compile error is emitted and {@code null} is returned; the
   * developer must add the PK or FK column to the selection.
   */
  private @Nullable String findSentinelMethodName(JoinRelation join) {
    if (join.childPkColumn() != null) {
      for (ScalarColumn col : join.columns()) {
        if (col.columnName().equals(join.childPkColumn())) {
          return col.methodName();
        }
      }
    }
    for (ScalarColumn col : join.columns()) {
      if (col.columnName().equals(join.childJoinColumn())) {
        return col.methodName();
      }
    }
    String projName = join.childSelectionElement().getSimpleName().toString();
    util.error(
        "[vajram-sql] Selection '"
            + projName
            + "' must project either its primary-key column"
            + (join.childPkColumn() != null ? " ('" + join.childPkColumn() + "')" : "")
            + " or its foreign-key column ('"
            + join.childJoinColumn()
            + "') so that absent LEFT JOIN rows can be detected reliably. "
            + "Add the PK or FK column as a method in '"
            + projName
            + "'.",
        join.childSelectionElement());
    return null;
  }

  /**
   * Returns the selection {@code methodName} (SQL alias suffix) to use as the deduplication key for
   * level-1 child rows in a nested join.
   *
   * <p>Unlike {@link #findSentinelMethodName} this only accepts the child PK — using the FK ({@code
   * childJoinColumn}) is wrong here because the FK holds the parent's PK value, which is identical
   * for every child of the same parent and would collapse all children to one entry.
   *
   * <p>If the child PK column is not selected, a compile error is emitted and {@code null} is
   * returned; the developer must add the PK column to the child selection.
   */
  private @Nullable String findDedupeKeyMethodName(JoinRelation join) {
    if (join.childPkColumn() != null) {
      for (ScalarColumn col : join.columns()) {
        if (col.columnName().equals(join.childPkColumn())) {
          return col.methodName();
        }
      }
    }
    String childSelectionName = join.childSelectionElement().getSimpleName().toString();
    util.error(
        "[vajram-sql] Selection '"
            + childSelectionName
            + "' must select its primary-key column"
            + (join.childPkColumn() != null ? " ('" + join.childPkColumn() + "')" : "")
            + " when used as a nested join (i.e. it itself is present in a List<Selection> method) of another Seleciton, "
            + "because the PK is required to deduplicate level-1 child rows. "
            + "Add the PK column as a method in '"
            + childSelectionName
            + "'.",
        join.childSelectionElement());
    return null;
  }

  /** Returns the package name of a join's selection element. */
  private String projPkg(JoinRelation join) {
    return util.processingEnv()
        .getElementUtils()
        .getPackageOf(join.childSelectionElement())
        .getQualifiedName()
        .toString();
  }

  // ─── Row getter ──────────────────────────────────────────────────────────────
  private CodeBlock rowGetter(String rowVar, String alias, TypeMirror type) {
    switch (type.getKind()) {
      case BOOLEAN:
        return CodeBlock.of("$L.getBoolean($S)", rowVar, alias);
      case SHORT:
        return CodeBlock.of("$L.getShort($S)", rowVar, alias);
      case INT:
        return CodeBlock.of("$L.getInteger($S)", rowVar, alias);
      case LONG:
        return CodeBlock.of("$L.getLong($S)", rowVar, alias);
      case FLOAT:
        return CodeBlock.of("$L.getFloat($S)", rowVar, alias);
      case DOUBLE:
        return CodeBlock.of("$L.getDouble($S)", rowVar, alias);
    }
    return switch (type.toString()) {
      case "java.lang.String" -> CodeBlock.of("$L.getString($S)", rowVar, alias);
      case "java.time.LocalDate" -> CodeBlock.of("$L.getLocalDate($S)", rowVar, alias);
      case "java.time.LocalDateTime" -> CodeBlock.of("$L.getLocalDateTime($S)", rowVar, alias);
      case "java.time.OffsetDateTime" -> CodeBlock.of("$L.getOffsetDateTime($S)", rowVar, alias);
      case "java.util.UUID" -> CodeBlock.of("$L.getUUID($S)", rowVar, alias);
      default -> CodeBlock.of("$L.getValue($S)", rowVar, alias);
    };
  }

  // ─── Serde deserialization helpers ──────────────────────────────────────────

}
