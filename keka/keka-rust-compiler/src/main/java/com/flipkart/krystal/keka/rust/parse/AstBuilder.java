package com.flipkart.krystal.keka.rust.parse;

import com.flipkart.krystal.keka.KekaLexer;
import com.flipkart.krystal.keka.KekaParser;
import com.flipkart.krystal.keka.KekaParser.Annotated_logic_blockContext;
import com.flipkart.krystal.keka.KekaParser.AnnotationContext;
import com.flipkart.krystal.keka.KekaParser.Annotation_defContext;
import com.flipkart.krystal.keka.KekaParser.Annotation_fieldContext;
import com.flipkart.krystal.keka.KekaParser.Annotation_field_typeContext;
import com.flipkart.krystal.keka.KekaParser.Annotation_valueContext;
import com.flipkart.krystal.keka.KekaParser.Annotation_value_atomContext;
import com.flipkart.krystal.keka.KekaParser.Block_valueContext;
import com.flipkart.krystal.keka.KekaParser.Computed_facetContext;
import com.flipkart.krystal.keka.KekaParser.Default_end_defContext;
import com.flipkart.krystal.keka.KekaParser.Dep_input_resolverContext;
import com.flipkart.krystal.keka.KekaParser.Dependency_callContext;
import com.flipkart.krystal.keka.KekaParser.Dependency_declarationContext;
import com.flipkart.krystal.keka.KekaParser.Dependency_invocationContext;
import com.flipkart.krystal.keka.KekaParser.Ending_defContext;
import com.flipkart.krystal.keka.KekaParser.Err_domainContext;
import com.flipkart.krystal.keka.KekaParser.Err_domain_entryContext;
import com.flipkart.krystal.keka.KekaParser.ExprContext;
import com.flipkart.krystal.keka.KekaParser.FieldContext;
import com.flipkart.krystal.keka.KekaParser.Func_callContext;
import com.flipkart.krystal.keka.KekaParser.Func_call_in_output_logicContext;
import com.flipkart.krystal.keka.KekaParser.Func_chainContext;
import com.flipkart.krystal.keka.KekaParser.GrouperContext;
import com.flipkart.krystal.keka.KekaParser.Handle_armContext;
import com.flipkart.krystal.keka.KekaParser.If_conditionContext;
import com.flipkart.krystal.keka.KekaParser.If_exprContext;
import com.flipkart.krystal.keka.KekaParser.Impl_permissionContext;
import com.flipkart.krystal.keka.KekaParser.Imports_declContext;
import com.flipkart.krystal.keka.KekaParser.Injection_declContext;
import com.flipkart.krystal.keka.KekaParser.Injection_declarationContext;
import com.flipkart.krystal.keka.KekaParser.Injections_listContext;
import com.flipkart.krystal.keka.KekaParser.Input_declarationContext;
import com.flipkart.krystal.keka.KekaParser.Inputs_declContext;
import com.flipkart.krystal.keka.KekaParser.Inputs_listContext;
import com.flipkart.krystal.keka.KekaParser.Keka_fileContext;
import com.flipkart.krystal.keka.KekaParser.LambdaContext;
import com.flipkart.krystal.keka.KekaParser.Lambda_bodyContext;
import com.flipkart.krystal.keka.KekaParser.Lambda_inputContext;
import com.flipkart.krystal.keka.KekaParser.Local_declarationContext;
import com.flipkart.krystal.keka.KekaParser.Logic_blockContext;
import com.flipkart.krystal.keka.KekaParser.Method_defContext;
import com.flipkart.krystal.keka.KekaParser.Model_defContext;
import com.flipkart.krystal.keka.KekaParser.Model_fieldContext;
import com.flipkart.krystal.keka.KekaParser.Model_field_listContext;
import com.flipkart.krystal.keka.KekaParser.Model_memberContext;
import com.flipkart.krystal.keka.KekaParser.Non_param_typeContext;
import com.flipkart.krystal.keka.KekaParser.NowTypeContext;
import com.flipkart.krystal.keka.KekaParser.Output_logicContext;
import com.flipkart.krystal.keka.KekaParser.Param_listContext;
import com.flipkart.krystal.keka.KekaParser.Permission_levelContext;
import com.flipkart.krystal.keka.KekaParser.PermissionsContext;
import com.flipkart.krystal.keka.KekaParser.ProgramContext;
import com.flipkart.krystal.keka.KekaParser.QualifiedNameContext;
import com.flipkart.krystal.keka.KekaParser.StatementContext;
import com.flipkart.krystal.keka.KekaParser.Top_level_file_elementContext;
import com.flipkart.krystal.keka.KekaParser.TypeContext;
import com.flipkart.krystal.keka.KekaParser.Union_variantContext;
import com.flipkart.krystal.keka.KekaParser.Unnamed_facetContext;
import com.flipkart.krystal.keka.KekaParser.Vajram_bodyContext;
import com.flipkart.krystal.keka.KekaParser.Vajram_defContext;
import com.flipkart.krystal.keka.KekaParser.Vajram_typeContext;
import com.flipkart.krystal.keka.rust.ast.Accessor;
import com.flipkart.krystal.keka.rust.ast.AnnotationDef;
import com.flipkart.krystal.keka.rust.ast.AnnotationDefFile;
import com.flipkart.krystal.keka.rust.ast.Callers;
import com.flipkart.krystal.keka.rust.ast.Callers.Caller;
import com.flipkart.krystal.keka.rust.ast.ComputedFacet;
import com.flipkart.krystal.keka.rust.ast.DepInputResolver;
import com.flipkart.krystal.keka.rust.ast.Dependency;
import com.flipkart.krystal.keka.rust.ast.DependencyInvocation;
import com.flipkart.krystal.keka.rust.ast.ErrDomain;
import com.flipkart.krystal.keka.rust.ast.Expr;
import com.flipkart.krystal.keka.rust.ast.Field;
import com.flipkart.krystal.keka.rust.ast.InjectionDecl;
import com.flipkart.krystal.keka.rust.ast.InputDecl;
import com.flipkart.krystal.keka.rust.ast.LogicBlock;
import com.flipkart.krystal.keka.rust.ast.ModelDef;
import com.flipkart.krystal.keka.rust.ast.ModelFile;
import com.flipkart.krystal.keka.rust.ast.OutputBlock;
import com.flipkart.krystal.keka.rust.ast.ParsedSource;
import com.flipkart.krystal.keka.rust.ast.SourceLocation;
import com.flipkart.krystal.keka.rust.ast.Statement;
import com.flipkart.krystal.keka.rust.ast.TypeRef;
import com.flipkart.krystal.keka.rust.ast.VajramAnnotation;
import com.flipkart.krystal.keka.rust.ast.VajramDef;
import com.flipkart.krystal.keka.rust.ast.VajramFile;
import com.flipkart.krystal.keka.rust.diag.Diagnostics;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.misc.Interval;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.TerminalNode;
import org.jspecify.annotations.Nullable;

/**
 * Builds the keka AST ({@code com.flipkart.krystal.keka.rust.ast}) from an ANTLR parse tree.
 * Grammar rule {@code expr} collapses every alternative into one unlabeled context class, so
 * alternatives are told apart by which optional accessor methods are non-null (checked in the
 * grammar's own alternative order) rather than by polymorphic visitor dispatch.
 */
public final class AstBuilder {

  private final Diagnostics diagnostics;
  private String currentFile = "<unknown>";

  public AstBuilder(Diagnostics diagnostics) {
    this.diagnostics = diagnostics;
  }

  /**
   * Parses and builds the AST for every Vajram declaration in one {@code .keka} source file.
   * Returns no declarations when that source contains a parsing error.
   */
  public List<VajramFile> buildAll(Path path, String source) {
    return buildSource(path, source).vajrams();
  }

  /**
   * Parses and builds the AST for every top-level declaration (Vajrams and annotation definitions)
   * in one {@code .keka} source file. Returns nothing when that source contains a parsing error.
   */
  public ParsedSource buildSource(Path path, String source) {
    currentFile = path.toString();
    int errorsBefore = diagnostics.errorCount();
    KekaLexer lexer = new KekaLexer(CharStreams.fromString(source, currentFile));
    KekaParser parser = new KekaParser(new CommonTokenStream(lexer));
    parser.removeErrorListeners();
    parser.addErrorListener(
        new BaseErrorListener() {
          @Override
          public void syntaxError(
              Recognizer<?, ?> recognizer,
              Object offendingSymbol,
              int line,
              int charPositionInLine,
              String msg,
              RecognitionException e) {
            diagnostics.error(new SourceLocation(currentFile, line, charPositionInLine + 1), msg);
          }
        });
    ProgramContext program = parser.program();
    if (diagnostics.errorCount() > errorsBefore) {
      return ParsedSource.EMPTY;
    }
    Keka_fileContext file = program.keka_file();
    List<String> packageSegments = toQualifiedName(file.package_decl().qualifiedName());
    List<VajramAnnotation> packageAnnotations =
        file.package_decl().annotation().stream().map(this::toVajramAnnotation).toList();
    List<VajramFile.ImportDecl> imports = file.imports_decl().stream().map(this::toImport).toList();
    List<VajramFile> vajrams = new ArrayList<>();
    List<AnnotationDefFile> annotationDefs = new ArrayList<>();
    List<ModelFile> models = new ArrayList<>();
    for (Top_level_file_elementContext element : file.top_level_file_element()) {
      if (element.model_def() != null) {
        models.add(
            new ModelFile(
                path,
                packageSegments,
                packageAnnotations,
                imports,
                toModelDef(element.model_def())));
      } else if (element.vajram_def() != null) {
        vajrams.add(
            toVajramFile(path, packageSegments, packageAnnotations, imports, element.vajram_def()));
      } else {
        annotationDefs.add(
            new AnnotationDefFile(
                path,
                packageSegments,
                packageAnnotations,
                imports,
                toAnnotationDef(element.type_def().annotation_def())));
      }
    }
    return new ParsedSource(List.copyOf(vajrams), List.copyOf(annotationDefs), List.copyOf(models));
  }

  private ModelDef toModelDef(Model_defContext ctx) {
    List<ModelDef.Variant> variants = null;
    if (ctx.LPAREN() == null) {
      variants =
          ctx.union_variant_list() == null
              ? List.of()
              : ctx.union_variant_list().union_variant().stream().map(this::toVariant).toList();
    }
    Callers usage = null;
    ModelDef.ImplPermission implPermission = null;
    if (ctx.permissions() != null) {
      usage = toCallers(ctx.permissions());
      if (ctx.permissions().impl_permission() != null) {
        implPermission = toImplPermission(ctx.permissions().impl_permission());
      }
    }
    List<ModelDef.Method> methods = new ArrayList<>();
    for (Model_memberContext member : ctx.model_member()) {
      methods.add(toMethod(member));
    }
    return new ModelDef(
        ctx.ID().getText(),
        ctx.annotation().stream().map(this::toVajramAnnotation).toList(),
        toModelFields(ctx.model_field_list()),
        variants,
        loc(ctx),
        ctx.ERR() != null,
        ctx.model_impl() == null ? null : ctx.model_impl().ID().getText(),
        usage,
        implPermission,
        List.copyOf(methods));
  }

  private ModelDef.ImplPermission toImplPermission(Impl_permissionContext ctx) {
    if (ctx.permission_level() != null) {
      return new ModelDef.ImplPermission(ctx.permission_level().getText(), List.of());
    }
    return new ModelDef.ImplPermission(null, ctx.ID().stream().map(TerminalNode::getText).toList());
  }

  /** A vajram in a model's body: a method, a named ending vajram, or the default end. */
  private ModelDef.Method toMethod(Model_memberContext member) {
    if (member.method_def() != null) {
      Method_defContext ctx = member.method_def();
      List<InputDecl> inputs =
          ctx.inputs_decl().inputs_list() == null
              ? List.of()
              : toInputsList(ctx.inputs_decl().inputs_list());
      boolean mutableThis = mutatesThis(ctx);
      VajramDef vajram =
          toVajramDef(
              ctx.annotation(),
              declaresEffect(ctx),
              ctx.ID().getText(),
              ctx.inputs_decl(),
              inputs,
              toType(ctx.output_decl().type()),
              ctx.output_decl().annotation(),
              ctx.injection_decl(),
              ctx.permissions(),
              ctx.vajram_body(),
              loc(ctx));
      return new ModelDef.Method(
          ModelDef.Method.Kind.METHOD, mutableThis, ctx.vajram_body() != null, vajram);
    }
    if (member.ending_def() != null) {
      Ending_defContext ctx = member.ending_def();
      List<InputDecl> inputs =
          ctx.inputs_decl().inputs_list() == null
              ? List.of()
              : toInputsList(ctx.inputs_decl().inputs_list());
      VajramDef vajram =
          toVajramDef(
              ctx.annotation(),
              ctx.MUTATION() != null,
              ctx.ID().getText(),
              ctx.inputs_decl(),
              inputs,
              toType(ctx.output_decl().type()),
              ctx.output_decl().annotation(),
              ctx.injection_decl(),
              ctx.permissions(),
              ctx.vajram_body(),
              loc(ctx));
      return new ModelDef.Method(ModelDef.Method.Kind.ENDING, false, true, vajram);
    }
    Default_end_defContext ctx = member.default_end_def();
    var suffix = ctx.completion_suffix();
    TypeRef output =
        new TypeRef(
            "void",
            List.of(),
            false,
            suffix != null && suffix.ERRABLE() != null,
            suffix != null && suffix.SOON() != null,
            suffix != null && suffix.LATER() != null,
            false,
            toErrDomain(ctx.err_domain()));
    VajramDef vajram =
        toVajramDef(
            ctx.annotation(),
            ctx.MUTATION() != null,
            ModelDef.DEFAULT_END_NAME,
            null,
            List.of(),
            output,
            List.of(),
            ctx.injection_decl(),
            null,
            ctx.vajram_body(),
            loc(ctx));
    return new ModelDef.Method(ModelDef.Method.Kind.DEFAULT_END, true, true, vajram);
  }

  /**
   * The {@code *} of a method: before {@code vj} it declares an external effect ({@code *vj}),
   * before the name it mutates the value ({@code vj *deposit}). Returns whether it mutates the
   * value.
   */
  private static boolean mutatesThis(Method_defContext ctx) {
    int vj = ctx.VJ().getSymbol().getTokenIndex();
    return ctx.MUTATION().stream().anyMatch(star -> star.getSymbol().getTokenIndex() > vj);
  }

  /** Whether a method declares an external effect: {@code *vj}. */
  private static boolean declaresEffect(Method_defContext ctx) {
    int vj = ctx.VJ().getSymbol().getTokenIndex();
    return ctx.MUTATION().stream().anyMatch(star -> star.getSymbol().getTokenIndex() < vj);
  }

  /** The name of the value a method is called on. */
  private static final String THIS = "this";

  private List<ModelDef.FieldDecl> toModelFields(@Nullable Model_field_listContext ctx) {
    return ctx == null ? List.of() : ctx.model_field().stream().map(this::toModelField).toList();
  }

  /** A bare name refers to an existing model; a name with a field list declares one. */
  private ModelDef.Variant toVariant(Union_variantContext ctx) {
    return new ModelDef.Variant(
        ctx.ID().getText(),
        ctx.LPAREN() == null ? null : toModelFields(ctx.model_field_list()),
        loc(ctx));
  }

  private ModelDef.FieldDecl toModelField(Model_fieldContext ctx) {
    return new ModelDef.FieldDecl(
        ctx.annotation().stream().map(this::toVajramAnnotation).toList(),
        toNowType(ctx.nowType()),
        ctx.ID().getText(),
        ctx.annotation_value() == null ? null : toAnnotationValue(ctx.annotation_value()),
        loc(ctx));
  }

  private AnnotationDef toAnnotationDef(Annotation_defContext ctx) {
    List<AnnotationDef.Parameter> parameters =
        ctx.annotation_def_field_list() == null
            ? List.of()
            : ctx.annotation_def_field_list().annotation_field().stream()
                .map(this::toAnnotationParameter)
                .toList();
    return new AnnotationDef(
        ctx.ID().getText(),
        ctx.annotation().stream().map(this::toVajramAnnotation).toList(),
        parameters,
        loc(ctx));
  }

  private AnnotationDef.Parameter toAnnotationParameter(Annotation_fieldContext ctx) {
    return new AnnotationDef.Parameter(
        ctx.ID().getText(),
        toAnnotationFieldType(ctx.annotation_field_type()),
        ctx.annotation_value() == null ? null : toAnnotationValue(ctx.annotation_value()),
        loc(ctx));
  }

  /** A scalar keeps its name; {@code [T]} becomes {@code List<T>}, as in the other type mapping. */
  private TypeRef toAnnotationFieldType(Annotation_field_typeContext ctx) {
    if (ctx.annotation_scalar_type() != null) {
      return TypeRef.simple(ctx.annotation_scalar_type().getText());
    }
    return new TypeRef(
        "List",
        List.of(toAnnotationFieldType(ctx.annotation_field_type())),
        false,
        false,
        false,
        false);
  }

  /**
   * The grammar already limits annotation values to constants; this keeps their shape as {@link
   * Expr}.
   */
  private Expr toAnnotationValue(Annotation_valueContext ctx) {
    if (ctx.annotation_value_atom() != null) {
      return toAnnotationValueAtom(ctx.annotation_value_atom());
    }
    String operator = ctx.PLUS() != null ? "+" : "*";
    return new Expr.BinaryOp(
        toAnnotationValue(ctx.annotation_value(0)),
        operator,
        toAnnotationValue(ctx.annotation_value(1)));
  }

  private Expr toAnnotationValueAtom(Annotation_value_atomContext ctx) {
    if (ctx.STRING_LITERAL() != null) {
      return new Expr.StringLiteral(ctx.STRING_LITERAL().getText());
    }
    if (ctx.NUM_LITERAL() != null) {
      return new Expr.IntLiteral(ctx.NUM_LITERAL().getText());
    }
    if (ctx.bool() != null) {
      return new Expr.BoolLiteral(ctx.bool().TRUE() != null);
    }
    if (ctx.annotation_array() != null) {
      return new Expr.Array(
          ctx.annotation_array().annotation_value().stream().map(this::toAnnotationValue).toList());
    }
    if (ctx.qualifiedName() != null) {
      return new Expr.VarUse(String.join(".", toQualifiedName(ctx.qualifiedName())), false);
    }
    return toAnnotationValue(ctx.annotation_value());
  }

  /** Parses one declaration, retaining the original API for single-Vajram callers. */
  public java.util.Optional<VajramFile> build(Path path, String source) {
    List<VajramFile> vajrams = buildAll(path, source);
    return vajrams.size() == 1 ? java.util.Optional.of(vajrams.get(0)) : java.util.Optional.empty();
  }

  private VajramFile toVajramFile(
      Path path,
      List<String> packageSegments,
      List<VajramAnnotation> packageAnnotations,
      List<VajramFile.ImportDecl> imports,
      Vajram_defContext vd) {
    return new VajramFile(path, packageSegments, packageAnnotations, imports, toVajramDef(vd));
  }

  private VajramFile.ImportDecl toImport(Imports_declContext ctx) {
    return new VajramFile.ImportDecl(ctx.ID().getText(), toQualifiedName(ctx.qualifiedName()));
  }

  private List<String> toQualifiedName(QualifiedNameContext ctx) {
    return ctx.ID().stream().map(TerminalNode::getText).toList();
  }

  private VajramDef toVajramDef(Vajram_defContext ctx) {
    List<InputDecl> inputs =
        ctx.inputs_decl().inputs_list() == null
            ? List.of()
            : toInputsList(ctx.inputs_decl().inputs_list());
    return toVajramDef(
        ctx.annotation(),
        ctx.MUTATION() != null,
        ctx.ID().getText(),
        ctx.inputs_decl(),
        inputs,
        toType(ctx.output_decl().type()),
        ctx.output_decl().annotation(),
        ctx.injection_decl(),
        ctx.permissions(),
        ctx.vajram_body(),
        loc(ctx));
  }

  /**
   * A vajram, or a method in a model's body. {@code body} is null for a method without one: its
   * output block is empty.
   */
  private VajramDef toVajramDef(
      List<AnnotationContext> annotationContexts,
      boolean declaresEffect,
      String name,
      @Nullable Inputs_declContext inputsDecl,
      List<InputDecl> inputs,
      TypeRef outputType,
      List<AnnotationContext> outputAnnotations,
      @Nullable Injection_declContext injectionDecl,
      @Nullable PermissionsContext permissions,
      @Nullable Vajram_bodyContext body,
      SourceLocation location) {
    List<VajramAnnotation> annotations = new ArrayList<>();
    for (AnnotationContext annotation : annotationContexts) {
      if (annotation.ID().getText().equals("bindInputsBy")) {
        continue; // binding comes from the separators: derived below, never written
      }
      annotations.add(toVajramAnnotation(annotation));
    }
    if (inputsDecl != null && positional(inputsDecl.inputs_list())) {
      annotations.add(
          new VajramAnnotation(
              "bindInputsBy",
              List.of(
                  new VajramAnnotation.Argument(
                      VajramAnnotation.VALUE, new Expr.VarUse("POS", false)))));
    }
    Callers callers = null;
    if (permissions != null) {
      if (permissions.impl_permission() != null) {
        diagnostics.error(
            loc(permissions.impl_permission()),
            "'impl:' says who may implement a trait or a model; a vajram cannot be implemented");
      }
      callers = toCallers(permissions);
    }
    List<InjectionDecl> injections =
        injectionDecl == null || injectionDecl.injections_list() == null
            ? List.of()
            : toInjectionsList(injectionDecl.injections_list());
    List<ComputedFacet> computedFacets =
        body == null
            ? List.of()
            : body.computed_facet().stream().map(this::toComputedFacet).toList();
    return new VajramDef(
        name,
        List.copyOf(annotations),
        inputs,
        outputType,
        outputAnnotations.stream().map(this::toVajramAnnotation).toList(),
        callers,
        injections,
        computedFacets,
        body == null
            ? new OutputBlock.Logic(List.of(), false, false, new LogicBlock(List.of(), null))
            : toOutputBlock(body),
        location,
        declaresEffect);
  }

  private VajramAnnotation toVajramAnnotation(AnnotationContext ctx) {
    if (ctx.annotation_param_list() == null) {
      return new VajramAnnotation(ctx.ID().getText(), List.of());
    }
    return new VajramAnnotation(
        ctx.ID().getText(),
        ctx.annotation_param_list().annotation_arg().stream()
            .map(
                argument ->
                    new VajramAnnotation.Argument(
                        argument.ID() == null ? VajramAnnotation.VALUE : argument.ID().getText(),
                        toAnnotationValue(argument.annotation_value())))
            .toList());
  }

  private ComputedFacet toComputedFacet(Computed_facetContext ctx) {
    if (ctx.field() != null) {
      return toField(ctx.field());
    }
    if (ctx.unnamed_facet() != null) {
      return toUnnamedFacet(ctx.unnamed_facet());
    }
    return toDependency(ctx.dependency_declaration());
  }

  /**
   * An unnamed facet has a name the source cannot spell. A vajram call ({@code f(...);}) is a
   * dependency whose value is ignored, declared {@code void}; an expression ({@code expr;}) or
   * {@code err e;} is a {@code void} field, {@code err e;} becoming {@code if (true) { err e; }
   * else { }}.
   */
  private ComputedFacet toUnnamedFacet(Unnamed_facetContext ctx) {
    String name = ComputedFacet.UNNAMED_PREFIX + (++uniqueCounter);
    if (ctx.dependency_invocation() != null) {
      DependencyInvocation invocation = toDependencyInvocation(ctx.dependency_invocation());
      return new Dependency(
          List.of(), TypeRef.simple("void"), invocation.fanout(), name, invocation, loc(ctx));
    }
    Expr value;
    if (ctx.err_stat() != null) {
      LogicBlock fail =
          new LogicBlock(List.of(new Statement.Fail(toExpr(ctx.err_stat().expr()))), null);
      value =
          new Expr.If(
              null,
              null,
              false,
              List.of(new Expr.IfArm(new Expr.BoolLiteral(true), null, null, fail)),
              new LogicBlock(List.of(), null),
              "__if" + (++uniqueCounter));
    } else {
      value = toExpr(ctx.expr());
    }
    return new Field(List.of(), TypeRef.simple("void"), false, name, value, loc(ctx));
  }

  private Field toField(FieldContext ctx) {
    return new Field(
        ctx.annotation().stream().map(this::toVajramAnnotation).toList(),
        toType(ctx.type()),
        ctx.FANOUT() != null,
        ctx.ID().getText(),
        toExpr(ctx.expr()),
        loc(ctx));
  }

  private Callers toCallers(PermissionsContext permissions) {
    var callers = permissions.callers();
    List<VajramAnnotation> annotations =
        callers.annotation().stream().map(this::toVajramAnnotation).toList();
    Permission_levelContext level = callers.permission_level();
    if (level != null) {
      if (level.PUBLIC() != null) {
        return new Callers.Public(annotations);
      }
      if (level.PRIVATE() != null) {
        return new Callers.Level(annotations, Callers.Level.PRIVATE);
      }
      if (level.PACKAGE() != null) {
        return new Callers.Level(annotations, Callers.Level.PACKAGE);
      }
      return new Callers.Level(annotations, Callers.Level.MODULE);
    }
    List<Caller> entries = new ArrayList<>();
    List<VajramAnnotation> pendingAnnotations = new ArrayList<>();
    for (ParseTree child : callers.children) {
      if (child instanceof AnnotationContext annotation) {
        pendingAnnotations.add(toVajramAnnotation(annotation));
      } else if (child instanceof TerminalNode terminal
          && terminal.getSymbol().getType() == KekaLexer.ID) {
        entries.add(new Caller(List.copyOf(pendingAnnotations), terminal.getText()));
        pendingAnnotations = new ArrayList<>();
      }
    }
    return new Callers.Named(entries);
  }

  /**
   * Whether inputs bind by position: they are separated by {@code ,} (or a single input is followed
   * by one). Mixing {@code ;} and {@code ,} is an error.
   */
  private boolean positional(@Nullable Inputs_listContext ctx) {
    if (ctx == null) {
      return false;
    }
    boolean commas = !ctx.COMMA().isEmpty();
    if (commas && !ctx.SEMI().isEmpty()) {
      diagnostics.error(
          loc(ctx),
          "Inputs are separated either by ';' (bound by name) or by ',' (bound by position), not"
              + " both");
    }
    return commas;
  }

  private List<InputDecl> toInputsList(Inputs_listContext ctx) {
    List<InputDecl> result = new ArrayList<>();
    for (Input_declarationContext decl : ctx.input_declaration()) {
      result.add(toInput(decl));
    }
    return result;
  }

  private InputDecl toInput(Input_declarationContext decl) {
    if (THIS.equals(decl.ID().getText())) {
      diagnostics.error(
          loc(decl), "'this' is implicit in a model's method, and cannot name an input elsewhere");
    }
    return new InputDecl(
        decl.annotation().stream().map(this::toVajramAnnotation).toList(),
        toNowType(decl.input_type().nowType()),
        decl.ID().getText());
  }

  private List<InjectionDecl> toInjectionsList(Injections_listContext ctx) {
    List<InjectionDecl> result = new ArrayList<>();
    for (Injection_declarationContext decl : ctx.injection_declaration()) {
      result.add(
          new InjectionDecl(
              decl.annotation().stream().map(this::toVajramAnnotation).toList(),
              toNowType(decl.injection_type().nowType()),
              decl.ID().getText()));
    }
    return result;
  }

  /** The only {@code #name}s the language defines: the batch of inputs, and a call's request. */
  private static final Set<String> GROUPER_NAMES = Set.of("batch", "req");

  private String grouperName(GrouperContext ctx) {
    String name = ctx.ID().getText();
    checkGrouperName(name, ctx);
    return name;
  }

  private void checkGrouperName(String name, ParserRuleContext ctx) {
    if (!GROUPER_NAMES.contains(name)) {
      diagnostics.error(loc(ctx), "Unknown '#" + name + "' - only #batch and #req are defined");
    }
  }

  /** A type with no completion marker: only an optional {@code ?} (inputs and injections). */
  private TypeRef toNowType(NowTypeContext ctx) {
    if (ctx.vajram_type() != null) {
      return toVajramType(ctx.vajram_type());
    }
    String name = typeName(ctx.non_param_type());
    boolean grouperType = isBareGrouper(ctx.non_param_type());
    List<TypeRef> typeArgs = ctx.nowType().stream().map(this::toNowType).toList();
    return new TypeRef(
        name,
        typeArgs,
        grouperType,
        ctx.ERRABLE() != null,
        false,
        false,
        ctx.MUTATION() != null,
        toErrDomain(ctx.err_domain()));
  }

  /**
   * {@code <...>} after an errable type: closed, empty ({@code <>}), open ({@code <err>}) or {@code
   * <_>}.
   */
  private @Nullable ErrDomain toErrDomain(@Nullable Err_domainContext ctx) {
    if (ctx == null) {
      return null;
    }
    List<Err_domain_entryContext> entries = ctx.err_domain_entry();
    if (entries.isEmpty()) {
      return ErrDomain.of(ErrDomain.Kind.EMPTY);
    }
    if (entries.size() == 1 && entries.get(0).ERR() != null) {
      return ErrDomain.of(ErrDomain.Kind.OPEN);
    }
    if (entries.size() == 1 && entries.get(0).getText().equals("_")) {
      return ErrDomain.of(ErrDomain.Kind.INFERRED);
    }
    List<String> names = new ArrayList<>();
    for (Err_domain_entryContext entry : entries) {
      if (entry.ERR() != null || entry.getText().equals("_")) {
        diagnostics.error(
            loc(entry),
            "'"
                + entry.getText()
                + "' stands alone in a domain: write '<err>' (open) or '<_>' (inferred), not a list"
                + " with it");
        continue;
      }
      names.add(entry.getText());
    }
    return new ErrDomain(ErrDomain.Kind.CLOSED, List.copyOf(names));
  }

  private TypeRef toType(TypeContext ctx) {
    if (ctx.vajram_type() != null) {
      return toVajramType(ctx.vajram_type());
    }
    String name = typeName(ctx.non_param_type());
    boolean grouperType = isBareGrouper(ctx.non_param_type());
    List<TypeRef> typeArgs = ctx.type().stream().map(this::toType).toList();
    var suffix = ctx.completion_suffix();
    return new TypeRef(
        name,
        typeArgs,
        grouperType,
        suffix != null && suffix.ERRABLE() != null,
        suffix != null && suffix.SOON() != null,
        suffix != null && suffix.LATER() != null,
        ctx.MUTATION() != null,
        toErrDomain(ctx.err_domain()));
  }

  /** The source text of {@code ctx}, with its original spacing. */
  private static String sourceText(ParserRuleContext ctx) {
    return ctx.getStart()
        .getInputStream()
        .getText(Interval.of(ctx.getStart().getStartIndex(), ctx.getStop().getStopIndex()));
  }

  /** The type of a lambda: {@code vj (u: User): bool}, or {@code *vj (...): T}. */
  private TypeRef toVajramType(Vajram_typeContext ctx) {
    List<TypeRef.VajramType.Input> inputs =
        ctx.vajram_type_input().stream()
            .map(input -> new TypeRef.VajramType.Input(input.ID().getText(), toType(input.type())))
            .toList();
    return TypeRef.ofVajram(inputs, toType(ctx.type()), ctx.MUTATION() != null);
  }

  /** A plain {@code #name} (this vajram's own generated type), not {@code vajram#name}. */
  private static boolean isBareGrouper(Non_param_typeContext ctx) {
    return ctx.ID() == null && ctx.grouper() != null;
  }

  private String typeName(Non_param_typeContext ctx) {
    if (ctx.ID() != null) {
      // `vajram#req` names a type generated for another vajram.
      return ctx.grouper() == null
          ? ctx.ID().getText()
          : ctx.ID().getText() + "#" + grouperName(ctx.grouper());
    } else if (ctx.STRING() != null) {
      return "string";
    } else if (ctx.VOID() != null) {
      return "void";
    }
    return grouperName(ctx.grouper());
  }

  private Dependency toDependency(Dependency_declarationContext ctx) {
    List<VajramAnnotation> annotations =
        ctx.annotation().stream().map(this::toVajramAnnotation).toList();
    return new Dependency(
        annotations,
        toType(ctx.type()),
        ctx.FANOUT() != null,
        ctx.ID().getText(),
        toDependencyInvocation(ctx.dependency_invocation()),
        loc(ctx));
  }

  private DependencyInvocation toDependencyInvocation(Dependency_invocationContext ctx) {
    return toDependencyInvocation(ctx.dependency_call());
  }

  private DependencyInvocation toDependencyInvocation(Dependency_callContext ctx) {
    List<DepInputResolver> resolvers =
        ctx.dep_input_resolver().stream().map(this::toDepInputResolver).toList();
    Expr.Call errableFallback = ctx.ERRABLE() != null ? toFuncCall(ctx.func_call(), false) : null;
    List<DependencyInvocation.AnnotatedBlock> extraBlocks =
        ctx.annotated_logic_block().stream().map(this::toAnnotatedBlock).toList();
    return new DependencyInvocation(
        ctx.FANOUT() != null,
        ctx.ID().getText(),
        resolvers,
        errableFallback,
        extraBlocks,
        loc(ctx));
  }

  private DependencyInvocation.AnnotatedBlock toAnnotatedBlock(Annotated_logic_blockContext ctx) {
    return new DependencyInvocation.AnnotatedBlock(
        ctx.annotation().stream().map(this::toVajramAnnotation).toList(),
        toLogicBlock(ctx.logic_block()));
  }

  private DepInputResolver toDepInputResolver(Dep_input_resolverContext ctx) {
    if (ctx.dep_input_resolver_stat() != null) {
      var stat = ctx.dep_input_resolver_stat();
      return new DepInputResolver.Stat(
          stat.ID().stream().map(TerminalNode::getText).toList(),
          stat.FANOUT() != null,
          stat.resolver_value().stream().map(value -> toExpr(value.expr())).toList(),
          stat.resolver_value().stream().map(value -> value.MUTATION() != null).toList());
    }
    var func = ctx.dep_input_resolver_func();
    return new DepInputResolver.Func(
        func.ID().stream().map(TerminalNode::getText).toList(),
        func.FANOUT() != null,
        new LogicBlock(
            func.statement().stream().map(this::toStatement).toList(),
            toYield(func.block_value())));
  }

  /**
   * The output logic, after a vajram's facets: a block of its own ({@code {...}}, {@code ~{...}} or
   * {@code ~~{...}}), or a single expression written directly. A single vajram call delegates the
   * output to that vajram.
   */
  private OutputBlock toOutputBlock(Vajram_bodyContext body) {
    Output_logicContext ctx = body.output_logic();
    if (ctx.dependency_call() != null) {
      return new OutputBlock.Delegate(toDependencyInvocation(ctx.dependency_call()));
    }
    if (ctx.logic_block() != null) {
      return new OutputBlock.Logic(
          ctx.annotation().stream().map(this::toVajramAnnotation).toList(),
          ctx.SOON() != null,
          ctx.LATER() != null,
          toLogicBlock(ctx.logic_block()));
    }
    return new OutputBlock.Logic(
        List.of(), false, false, new LogicBlock(List.of(), toYield(ctx.block_value())));
  }

  private LogicBlock toLogicBlock(Logic_blockContext ctx) {
    return new LogicBlock(
        ctx.statement().stream().map(this::toStatement).toList(), toYield(ctx.block_value()));
  }

  private com.flipkart.krystal.keka.rust.ast.@Nullable YieldStatement toYield(
      @Nullable Block_valueContext ctx) {
    if (ctx == null) {
      return null;
    }
    return new com.flipkart.krystal.keka.rust.ast.YieldStatement(
        ctx.expr().stream().map(this::toExpr).toList());
  }

  private Statement toStatement(StatementContext ctx) {
    if (ctx.assign_stat() != null) {
      var stat = ctx.assign_stat();
      Local_declarationContext decl = stat.local_declaration();
      if (decl == null) {
        return new Statement.Expression(toExpr(stat.expr()));
      }
      return new Statement.Assign(
          new InputDecl(
              decl.annotation().stream().map(this::toVajramAnnotation).toList(),
              toType(decl.type()),
              decl.ID().getText()),
          toExpr(stat.expr()));
    }
    return new Statement.Fail(toExpr(ctx.err_stat().expr()));
  }

  private Expr.Call toFuncCall(Func_callContext ctx, boolean unused) {
    return new Expr.Call(
        ctx.ID().getText(), toArgs(ctx.param_list()), false, false, argNames(ctx.param_list()));
  }

  private Expr.Call toCall(Func_call_in_output_logicContext ctx, boolean isNew, boolean isSpecial) {
    if (isSpecial) {
      checkGrouperName(ctx.ID().getText(), ctx);
    }
    return new Expr.Call(
        ctx.ID().getText(), toArgs(ctx.param_list()), isNew, isSpecial, argNames(ctx.param_list()));
  }

  /**
   * A lambda. Its inputs are renamed to names unique within the compilation, as {@code isa}
   * bindings are, so that later passes (which do not track scopes) can type them and they shadow
   * enclosing names inside the body. A written output type takes a block body.
   */
  private Expr toLambda(LambdaContext ctx) {
    List<Expr.Lambda.Input> inputs = new ArrayList<>();
    var list = ctx.lambda_inputs_or_body();
    if (ctx.LPAREN() != null
        && (ctx.lambda_body() == null || (list != null && list.expr() != null))) {
      String inside = list == null ? "" : sourceText(list);
      diagnostics.error(
          loc(ctx),
          "A '(' right after 'vj' opens the lambda's input list, which holds only input names (each"
              + " with an optional type). To give the body in parentheses, write an empty input"
              + " list first: 'vj () ("
              + inside
              + ")'");
      return new Expr.Lambda(
          List.of(), null, ctx.MUTATION() != null, new LogicBlock(List.of(), null), false);
    }
    java.util.Map<String, String> scope = new java.util.HashMap<>();
    if (list != null) {
      for (Lambda_inputContext input : list.lambda_inputs().lambda_input()) {
        String unique = uniqueBinding(input.ID().getText());
        scope.put(input.ID().getText(), unique);
        inputs.add(
            new Expr.Lambda.Input(unique, input.type() == null ? null : toType(input.type())));
      }
    }
    TypeRef output = ctx.type() == null ? null : toType(ctx.type());
    Lambda_bodyContext body = ctx.lambda_body();
    if (output != null && body.logic_block() == null) {
      diagnostics.error(
          loc(body),
          "A lambda with a written output type takes a block body: write '{ "
              + body.getText()
              + " }'");
    }
    bindingScopes.push(scope);
    try {
      LogicBlock block =
          body.logic_block() != null
              ? toLogicBlock(body.logic_block())
              : new LogicBlock(
                  List.of(),
                  new com.flipkart.krystal.keka.rust.ast.YieldStatement(
                      List.of(toExpr(body.expr()))));
      return new Expr.Lambda(
          List.copyOf(inputs), output, ctx.MUTATION() != null, block, body.logic_block() != null);
    } finally {
      bindingScopes.pop();
    }
  }

  private List<Expr> toArgs(Param_listContext ctx) {
    if (!ctx.named_arg().isEmpty()) {
      return ctx.named_arg().stream().map(arg -> toExpr(arg.expr())).toList();
    }
    return ctx.expr().stream().map(this::toExpr).toList();
  }

  private static List<String> argNames(@Nullable Param_listContext ctx) {
    return ctx == null
        ? List.of()
        : ctx.named_arg().stream().map(arg -> arg.ID().getText()).toList();
  }

  private Expr.FuncChain toFuncChain(Func_chainContext ctx) {
    List<Expr.Call> calls =
        ctx.func_call_in_output_logic().stream().map(c -> toCall(c, false, false)).toList();
    List<Accessor> connectors = ctx.accessor().stream().map(this::toAccessor).toList();
    return new Expr.FuncChain(calls, connectors);
  }

  private Accessor toAccessor(KekaParser.AccessorContext ctx) {
    boolean soon = ctx.SOON() != null;
    boolean errable = ctx.ERRABLE() != null;
    boolean dot = ctx.DOT() != null;
    if (ctx.MUTATION() != null) {
      return Accessor.DOT_MUTABLE;
    }
    if (soon && errable && dot) {
      return Accessor.SOON_ERRABLE_DOT;
    }
    if (soon && errable) {
      return Accessor.SOON_ERRABLE;
    }
    if (soon && dot) {
      return Accessor.SOON_DOT;
    }
    if (errable && dot) {
      return Accessor.ERRABLE_DOT;
    }
    if (soon) {
      return Accessor.SOON;
    }
    if (errable) {
      return Accessor.ERRABLE;
    }
    return Accessor.DOT;
  }

  /**
   * Grammar rule {@code expr} has one unlabeled context class for every alternative, so
   * alternatives are distinguished by which optional accessor is non-null, checked in the same
   * order as the grammar's own alternatives.
   */
  private Expr toExpr(ExprContext ctx) {
    int childExprs = ctx.expr().size();
    if (childExprs == 0) {
      if (ctx.var_use() != null) {
        return new Expr.VarUse(
            boundName(ctx.var_use().ID().getText()), ctx.var_use().ERRABLE() != null);
      }
      if (ctx.STRING_LITERAL() != null) {
        return new Expr.StringLiteral(ctx.STRING_LITERAL().getText());
      }
      if (ctx.NUM_LITERAL() != null) {
        return new Expr.IntLiteral(ctx.NUM_LITERAL().getText());
      }
      if (ctx.FLOAT_LITERAL() != null) {
        return new Expr.FloatLiteral(ctx.FLOAT_LITERAL().getText());
      }
      if (ctx.bool() != null) {
        return new Expr.BoolLiteral(ctx.bool().TRUE() != null);
      }
      if (ctx.func_chain() != null) {
        return toFuncChain(ctx.func_chain());
      }
      if (ctx.func_call_in_output_logic() != null) {
        return toCall(ctx.func_call_in_output_logic(), ctx.NEW() != null, ctx.HASH() != null);
      }
      if (ctx.if_expr() != null) {
        return toIf(ctx.if_expr());
      }
      if (ctx.new_model() != null) {
        var ids = ctx.new_model().ID();
        String name =
            ids.size() == 1
                ? ids.get(0).getText()
                : ModelDef.inlineVariantName(ids.get(0).getText(), ids.get(1).getText());
        return new Expr.NewModel(
            name,
            ctx.new_model().model_arg().stream()
                .map(
                    argument ->
                        new Expr.NewModel.Argument(
                            argument.ID().getText(), toExpr(argument.expr())))
                .toList());
      }
      if (ctx.grouper() != null) {
        return new Expr.GrouperRef(grouperName(ctx.grouper()));
      }
      if (ctx.array_expr() != null) {
        return new Expr.Array(ctx.array_expr().expr().stream().map(this::toExpr).toList());
      }
      if (ctx.lambda() != null) {
        return toLambda(ctx.lambda());
      }
      diagnostics.error(loc(ctx), "Unrecognized primary expression: " + ctx.getText());
      return new Expr.VarUse(ctx.getText(), false);
    }
    if (childExprs == 1) {
      Expr target = toExpr(ctx.expr(0));
      if (ctx.ISA() != null) {
        boolean named = ctx.COLON() != null;
        String written = named ? ctx.ID(0).getText() : null;
        return new Expr.IsTest(
            target,
            ctx.ID(named ? 1 : 0).getText(),
            written == null || written.equals("_") ? null : uniqueBinding(written),
            ctx.NOT() != null);
      }
      if (ctx.LPAREN() != null) {
        return target; // grouping is kept by the tree's shape
      }
      if (ctx.NOT() != null) {
        return new Expr.Not(target);
      }
      if (ctx.NEG() != null) {
        return new Expr.Neg(target);
      }
      if (ctx.accessor() != null && ctx.func_chain() != null) {
        return new Expr.ChainedCall(
            target, toAccessor(ctx.accessor()), toFuncChain(ctx.func_chain()));
      }
      if (ctx.accessor() != null && !ctx.ID().isEmpty()) {
        Accessor accessor = toAccessor(ctx.accessor());
        if (accessor == Accessor.DOT_MUTABLE) {
          diagnostics.error(
              loc(ctx), "'.*' calls a method that mutates its value: write '.*name(...)'");
        }
        return new Expr.MemberAccess(target, accessor, ctx.ID(0).getText());
      }
      if (!ctx.ID().isEmpty()) {
        return new Expr.MethodRef(target, ctx.ID(0).getText());
      }
      diagnostics.error(loc(ctx), "Unrecognized unary/postfix expression: " + ctx.getText());
      return target;
    }
    // childExprs == 2: a binary operator, optionally negated (`a not eq b`).
    Expr left = toExpr(ctx.expr(0));
    Expr right = toExpr(ctx.expr(1));
    Expr binary = new Expr.BinaryOp(left, binaryOperator(ctx.op.getType()), right);
    return ctx.NOT() != null ? new Expr.Not(binary) : binary;
  }

  /** Bindings made by enclosing {@code isa} arms: the name written, to its unique name. */
  private final java.util.Deque<java.util.Map<String, String>> bindingScopes =
      new java.util.ArrayDeque<>();

  /** Numbers the conditionals and bindings of one file, to give them unique names. */
  private int uniqueCounter;

  /** The unique name of a binding in scope, or the name itself. */
  private String boundName(String name) {
    for (java.util.Map<String, String> scope : bindingScopes) {
      String unique = scope.get(name);
      if (unique != null) {
        return unique;
      }
    }
    return name;
  }

  /** A name unique within the compilation for a binding: {@code c} becomes {@code c__7}. */
  private String uniqueBinding(String written) {
    return written + "__" + (++uniqueCounter);
  }

  /**
   * An arm's binding is renamed to a name unique within the compilation, so that later passes
   * (which do not track scopes) can give it its own type, and a binding never clashes with a facet.
   * It is in scope only in its arm's block.
   */
  /**
   * {@code if (x? isa ...)}: the value's arms, an {@code err} group of error arms, and {@code
   * nil)}. Arms are written as in an {@code isa} test ({@code s: Statement)}, {@code _: NotFound)},
   * or a catch-all {@code e)}).
   */
  private Expr toHandle(If_exprContext ctx) {
    String subjectName = "__if" + (++uniqueCounter);
    Expr subject = new Expr.VarUse(boundName(ctx.ID().getText()), false);
    List<Expr.IfArm> arms = new ArrayList<>();
    for (Handle_armContext handleArm : ctx.handle_arm()) {
      boolean errors = handleArm.ERR() != null;
      for (int i = 0; i < handleArm.if_condition().size(); i++) {
        Expr.IfArm arm =
            toHandleArm(
                handleArm.if_condition(i),
                handleArm.logic_block(i),
                errors ? Expr.ArmKind.ERROR : Expr.ArmKind.VALUE);
        if (arm != null) {
          arms.add(arm);
        }
      }
    }
    LogicBlock elseBlock = ctx.ELSE() == null ? null : toLogicBlock(ctx.logic_block(0));
    return new Expr.If(subject, Expr.If.HANDLE, false, arms, elseBlock, subjectName);
  }

  /**
   * A later arm of an {@code isa} test: {@code Rect)} (match without binding), {@code r: Rect)}
   * (match and bind), {@code _)} (a catch-all), {@code v: _)} (a catch-all that binds), or {@code
   * nil)}. A null variant is a catch-all; a null name binds nothing.
   */
  private record ArmPattern(@Nullable String variant, @Nullable String written, boolean nil) {}

  private @Nullable ArmPattern armPattern(If_conditionContext condition) {
    if (condition.STRING() != null) {
      return new ArmPattern("string", null, false);
    }
    if (condition.expr() == null) {
      String written = condition.ID().getText();
      String type = condition.arm_type().getText();
      return new ArmPattern(
          type.equals("_") ? null : type, written.equals("_") ? null : written, false);
    }
    String name = typeName(condition.expr());
    if (name == null) {
      return null;
    }
    if (name.equals("_")) {
      return new ArmPattern(null, null, false);
    }
    if (name.equals("nil")) {
      return new ArmPattern(null, null, true);
    }
    return new ArmPattern(name, null, false);
  }

  /** {@code Card} or {@code StatementError.TooLate} written as an expression, or null. */
  private static @Nullable String typeName(ExprContext ctx) {
    if (ctx.var_use() != null && ctx.var_use().ERRABLE() == null && ctx.expr().isEmpty()) {
      return ctx.var_use().ID().getText();
    }
    if (ctx.expr().size() == 1
        && ctx.accessor() != null
        && ctx.accessor().getText().equals(".")
        && ctx.func_chain() == null
        && ctx.ID().size() == 1) {
      String outer = typeName(ctx.expr(0));
      return outer == null || outer.contains(".") ? null : outer + "." + ctx.ID(0).getText();
    }
    return null;
  }

  private Expr.@Nullable IfArm toHandleArm(
      If_conditionContext condition, Logic_blockContext block, Expr.ArmKind kind) {
    ArmPattern pattern = armPattern(condition);
    if (pattern == null || (pattern.nil() && kind != Expr.ArmKind.VALUE)) {
      diagnostics.error(
          loc(condition),
          "An arm of 'if (x? isa ...)' is 's: Statement' (bind), 'NotFound' (match without"
              + " binding), '_' or 'v: _' (a catch-all), or 'nil'");
      return null;
    }
    if (pattern.nil()) {
      return new Expr.IfArm(null, null, null, toLogicBlock(block), Expr.ArmKind.NIL);
    }
    String variant = pattern.variant();
    String written = pattern.written();
    String binding = written == null ? null : uniqueBinding(written);
    java.util.Map<String, String> scope = new java.util.HashMap<>();
    if (written != null) {
      scope.put(written, binding);
    }
    bindingScopes.push(scope);
    LogicBlock body = toLogicBlock(block);
    bindingScopes.pop();
    return new Expr.IfArm(null, variant, binding, body, kind);
  }

  private Expr toIf(If_exprContext ctx) {
    if (ctx.ERRABLE() != null) {
      return toHandle(ctx);
    }
    String subjectName = "__if" + (++uniqueCounter);
    List<If_conditionContext> conditions = ctx.if_condition();
    List<Logic_blockContext> blocks = ctx.logic_block();
    LogicBlock elseBlock =
        blocks.size() > conditions.size() ? toLogicBlock(blocks.get(conditions.size())) : null;
    ExprContext first = conditions.get(0).expr();
    if (first == null) {
      diagnostics.error(
          loc(conditions.get(0)),
          "The first arm of an 'if' needs a whole condition, such as 'shape isa c: Circle'");
      return new Expr.BoolLiteral(false);
    }
    boolean variantTest = first.ISA() != null;
    boolean comparison =
        !variantTest
            && first.op != null
            && first.expr().size() == 2
            && COMPARISONS.contains(first.op.getType());
    if (conditions.size() == 1 && !variantTest) {
      // One arm with a plain bool condition.
      Expr.IfArm arm = new Expr.IfArm(toExpr(first), null, null, toLogicBlock(blocks.get(0)));
      return new Expr.If(null, null, false, List.of(arm), elseBlock, subjectName);
    }
    if (!variantTest && !comparison) {
      diagnostics.error(
          loc(first),
          "An 'if' with several arms needs a comparison ('eq', 'same', 'lt', 'le', 'gt', 'ge' or"
              + " 'isa') as"
              + " the first condition's top-level operator, whose subject the later arms reuse");
      return new Expr.BoolLiteral(false);
    }
    Expr subject = toExpr(first.expr(0));
    List<Expr.IfArm> arms = new ArrayList<>();
    for (int i = 0; i < conditions.size(); i++) {
      If_conditionContext condition = conditions.get(i);
      Logic_blockContext block = blocks.get(i);
      if (variantTest) {
        String variant;
        String written;
        if (i == 0) {
          boolean named = first.COLON() != null;
          variant = first.ID(named ? 1 : 0).getText();
          written = named ? first.ID(0).getText() : null;
        } else {
          ArmPattern pattern = armPattern(condition);
          if (pattern == null || pattern.nil()) {
            diagnostics.error(
                loc(condition),
                "An arm of an 'isa' test is 'r: Rect' (bind the variant), 'Rect' (match it"
                    + " without binding), or '_' / 'v: _' (a catch-all)");
            continue;
          }
          variant = pattern.variant();
          written = pattern.written();
        }
        if ("_".equals(written)) {
          written = null;
        }
        String binding = written == null ? null : uniqueBinding(written);
        java.util.Map<String, String> scope = new java.util.HashMap<>();
        if (written != null) {
          scope.put(written, binding);
        }
        bindingScopes.push(scope);
        LogicBlock body = toLogicBlock(block);
        bindingScopes.pop();
        arms.add(new Expr.IfArm(null, variant, binding, body));
      } else {
        Expr operand;
        if (i == 0) {
          operand = toExpr(first.expr(1));
        } else if (condition.expr() != null) {
          operand = toExpr(condition.expr());
        } else {
          diagnostics.error(
              loc(condition), "Only an arm of an 'isa' test can bind a name ('r: Rect')");
          continue;
        }
        arms.add(new Expr.IfArm(operand, null, null, toLogicBlock(block)));
      }
    }
    String operator = variantTest ? Expr.If.ISA : binaryOperator(first.op.getType());
    return new Expr.If(subject, operator, first.NOT() != null, arms, elseBlock, subjectName);
  }

  private static final Set<Integer> COMPARISONS =
      Set.of(
          KekaLexer.IS_EQ, KekaLexer.SAME, KekaLexer.LT, KekaLexer.LE, KekaLexer.GT, KekaLexer.GE);

  /** A binary operator's AST spelling: the Rust operator it means for built-in types. */
  private static String binaryOperator(int token) {
    return switch (token) {
      case KekaLexer.PLUS -> "+";
      case KekaLexer.SUB -> "-";
      case KekaLexer.MUL -> "*";
      case KekaLexer.DIV -> "/";
      case KekaLexer.REM -> "%";
      case KekaLexer.LT -> "<";
      case KekaLexer.LE -> "<=";
      case KekaLexer.GT -> ">";
      case KekaLexer.GE -> ">=";
      case KekaLexer.IS_EQ -> "==";
      case KekaLexer.SAME -> "same";
      case KekaLexer.AND -> "&&";
      case KekaLexer.OR -> "||";
      default -> throw new IllegalStateException("Unknown binary operator token " + token);
    };
  }

  private SourceLocation loc(ParserRuleContext ctx) {
    return new SourceLocation(
        currentFile, ctx.getStart().getLine(), ctx.getStart().getCharPositionInLine() + 1);
  }
}
