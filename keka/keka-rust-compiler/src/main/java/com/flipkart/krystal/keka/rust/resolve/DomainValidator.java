package com.flipkart.krystal.keka.rust.resolve;

import com.flipkart.krystal.keka.rust.ast.Callers;
import com.flipkart.krystal.keka.rust.ast.Completion;
import com.flipkart.krystal.keka.rust.ast.ComputedFacet;
import com.flipkart.krystal.keka.rust.ast.DepInputResolver;
import com.flipkart.krystal.keka.rust.ast.Dependency;
import com.flipkart.krystal.keka.rust.ast.DependencyInvocation;
import com.flipkart.krystal.keka.rust.ast.ErrDomain;
import com.flipkart.krystal.keka.rust.ast.Expr;
import com.flipkart.krystal.keka.rust.ast.Field;
import com.flipkart.krystal.keka.rust.ast.InputDecl;
import com.flipkart.krystal.keka.rust.ast.LogicBlock;
import com.flipkart.krystal.keka.rust.ast.ModelDef;
import com.flipkart.krystal.keka.rust.ast.ModelFile;
import com.flipkart.krystal.keka.rust.ast.OutputBlock;
import com.flipkart.krystal.keka.rust.ast.SourceLocation;
import com.flipkart.krystal.keka.rust.ast.Statement;
import com.flipkart.krystal.keka.rust.ast.TypeRef;
import com.flipkart.krystal.keka.rust.ast.VajramFile;
import com.flipkart.krystal.keka.rust.diag.Diagnostics;
import com.flipkart.krystal.keka.rust.system.SystemVajram;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

/**
 * Infers and checks error domains (see "Error domains" in the language spec).
 *
 * <p>A vajram's body errors are the errors it fails with ({@code err new ...;}), the errors of the
 * operations it uses (integer overflow, division by a value that may be zero), and the domains of
 * the callees whose errors it propagates (plain {@code T} dependencies, unhandled inline calls, and
 * the vajram its output delegates to). Callers see a vajram's domain as its signature states it:
 *
 * <ul>
 *   <li>written ({@code <X, Y>}, {@code <>}, {@code <err>}): as written, checked against the body;
 *   <li>bare or {@code <_>} on a vajram that is not {@code public}: the inferred body errors;
 *   <li>bare on a {@code public} now vajram: {@code <>}; on a {@code public} soon or later vajram,
 *       a compile error.
 * </ul>
 *
 * A soon or later vajram's domain also holds its delegation errors. Since callees' domains feed
 * their callers', body errors are inferred to a fixed point. Inputs and model fields are nullable
 * by default (bare {@code T?} is {@code T?<>}): a value whose errors they cannot hold is a compile
 * error.
 */
final class DomainValidator {

  /** A set of error models, or open: any error. */
  record Domain(boolean open, Set<String> errors) {

    static final Domain EMPTY = new Domain(false, Set.of());
    static final Domain OPEN = new Domain(true, Set.of());

    static Domain of(java.util.Collection<String> errors) {
      return new Domain(false, Set.copyOf(errors));
    }

    Domain plus(Domain other) {
      if (open || other.open) {
        return OPEN;
      }
      Set<String> union = new LinkedHashSet<>(errors);
      union.addAll(other.errors);
      return new Domain(false, Set.copyOf(union));
    }

    Domain minus(java.util.Collection<String> removed) {
      if (open) {
        return this;
      }
      Set<String> rest = new LinkedHashSet<>(errors);
      rest.removeAll(removed);
      return new Domain(false, Set.copyOf(rest));
    }

    boolean covers(Domain other) {
      return open || (!other.open && errors.containsAll(other.errors));
    }

    /** The errors of {@code other} this domain does not hold, sorted, for messages. */
    String missingFrom(Domain other) {
      if (other.open) {
        return "any error (an open domain)";
      }
      Set<String> missing = new TreeSet<>(other.errors);
      missing.removeAll(errors);
      return String.join(", ", missing);
    }

    String describe() {
      return open ? "<err>" : "<" + String.join(", ", new TreeSet<>(errors)) + ">";
    }
  }

  private final List<VajramFile> files;
  private final SymbolTable table;
  private final Diagnostics diagnostics;

  /** Each vajram's inferred body errors, by name: grown to a fixed point. */
  private final Map<String, Domain> bodies = new HashMap<>();

  private DomainValidator(List<VajramFile> files, SymbolTable table, Diagnostics diagnostics) {
    this.files = files;
    this.table = table;
    this.diagnostics = diagnostics;
  }

  static void validate(List<VajramFile> files, SymbolTable table, Diagnostics diagnostics) {
    DomainValidator validator = new DomainValidator(files, table, diagnostics);
    validator.checkWrittenDomains();
    validator.infer();
    for (VajramFile file : files) {
      validator.check(file);
    }
  }

  // ---- What callers see ----

  private static boolean isPublic(VajramFile file) {
    return file.vajram().callers() instanceof Callers.Public;
  }

  /** The domain a vajram's callers see: its signature, plus its delegation errors. */
  private Domain signature(VajramFile file) {
    Completion completion = table.completionOf(file);
    Domain delegation = Domain.of(SymbolTable.delegationErrors(completion));
    if (!table.isErrable(file)) {
      return Domain.EMPTY;
    }
    ErrDomain written = file.vajram().outputType().domain();
    Domain body = bodies.getOrDefault(file.vajram().name(), Domain.EMPTY);
    Domain base;
    if (written == null) {
      if (!isPublic(file)) {
        base = body;
      } else {
        // A public now vajram's bare `T?` is nullable; a public soon or later one must declare
        // its domain (reported in check), and is treated as open meanwhile.
        base = completion == Completion.NOW ? Domain.EMPTY : Domain.OPEN;
      }
    } else {
      base =
          switch (written.kind()) {
            case CLOSED -> resolve(written.names());
            case EMPTY -> Domain.EMPTY;
            case OPEN -> Domain.OPEN;
            case INFERRED -> body;
          };
    }
    return base.plus(delegation);
  }

  /** The domain of the vajram (or system vajram) an invocation calls. */
  private Domain calleeDomain(VajramFile caller, String vajramName) {
    VajramFile callee = table.lookup(vajramName);
    if (callee != null) {
      return signature(callee);
    }
    return SystemVajram.lookup(vajramName, caller.imports())
        .map(system -> Domain.of(SymbolTable.delegationErrors(system.completion())))
        .orElse(Domain.EMPTY);
  }

  /** The error models a written list names, with unions flattened into their variants. */
  private Domain resolve(List<String> names) {
    Set<String> errors = new LinkedHashSet<>();
    for (String name : names) {
      ModelDef model = table.model(name);
      if (model == null) {
        continue; // reported by checkWrittenDomains
      }
      if (model.isUnion()) {
        errors.addAll(table.variantsOf(model));
      } else {
        errors.add(name);
      }
    }
    return Domain.of(errors);
  }

  /** A written domain on a type, or {@code bare} when none is written. */
  private Domain writtenOr(TypeRef type, Domain bare) {
    ErrDomain written = type.domain();
    if (written == null) {
      return bare;
    }
    return switch (written.kind()) {
      case CLOSED -> resolve(written.names());
      case EMPTY -> Domain.EMPTY;
      case OPEN -> Domain.OPEN;
      case INFERRED -> bare;
    };
  }

  // ---- Inference ----

  private void infer() {
    boolean changed = true;
    while (changed) {
      changed = false;
      for (VajramFile file : files) {
        Domain body = bodyErrors(file);
        Domain previous = bodies.put(file.vajram().name(), body);
        if (!body.equals(previous)) {
          changed = true;
        }
      }
    }
  }

  /** The errors a vajram's body can fail with, given its callees' current domains. */
  private Domain bodyErrors(VajramFile file) {
    ExprTypes types = new ExprTypes(table, file);
    Domain[] body = {Domain.EMPTY};
    Set<Expr> handled = Collections.newSetFromMap(new IdentityHashMap<>());
    Set<Expr.FuncChain> methodChains = Collections.newSetFromMap(new IdentityHashMap<>());
    forEachExpr(
        file,
        expr -> {
          if (expr instanceof Expr.ChainedCall chained) {
            methodChains.add(chained.call());
            if (chained.accessor().hasErrable()) {
              handled.add(chained.target());
            }
          }
        });
    for (ComputedFacet facet : file.vajram().computedFacets()) {
      if (facet instanceof Field field && field.type().errable()) {
        handled.add(field.value());
      }
    }
    forEachExpr(
        file, expr -> body[0] = body[0].plus(exprErrors(file, types, expr, handled, methodChains)));
    Map<String, Domain> caught = caughtByCatchAlls(file);
    forEachFail(file, thrown -> body[0] = body[0].plus(failErrors(types, thrown, caught)));
    for (ComputedFacet facet : file.vajram().computedFacets()) {
      if (facet instanceof Dependency dependency && !handlesErrors(dependency.type())) {
        body[0] = body[0].plus(calleeDomain(file, dependency.invocation().vajramName()));
      }
    }
    if (file.vajram().outputBlock() instanceof OutputBlock.Delegate delegate) {
      body[0] = body[0].plus(calleeDomain(file, delegate.invocation().vajramName()));
    }
    // A vajram's own delegation errors are added by its signature, not its body.
    return body[0].minus(SymbolTable.delegationErrors(table.completionOf(file)));
  }

  /** The errors one expression adds by itself (not those of its parts). */
  private Domain exprErrors(
      VajramFile file,
      ExprTypes types,
      Expr expr,
      Set<Expr> handled,
      Set<Expr.FuncChain> methodChains) {
    if (expr instanceof Expr.BinaryOp binary) {
      TypeRef[] operands = types.operandTypes(binary);
      if (operands[0] == null || !ExprTypes.isInteger(operands[0])) {
        return Domain.EMPTY;
      }
      return switch (binary.operator()) {
        case "+", "-", "*" -> Domain.of(List.of("Overflow"));
        case "/", "%" ->
            ExprTypes.isNonZeroConstant(binary.right()) || handled.contains(binary)
                ? Domain.EMPTY
                : Domain.of(List.of("DivideByZero"));
        default -> Domain.EMPTY;
      };
    }
    if (expr instanceof Expr.FuncChain chain
        && !methodChains.contains(chain)
        && !handled.contains(chain)) {
      Expr.Call call = chain.calls().get(0);
      VajramFile callee = call.isNew() || call.isSpecial() ? null : table.lookup(call.name());
      if (callee != null && table.isErrable(callee)) {
        return signature(callee);
      }
    }
    return Domain.EMPTY;
  }

  /**
   * The errors an {@code err} statement fails with: its model, a union's variants, or, for an error
   * caught by a catch-all ({@code e) { err e; }}), the errors that catch-all takes.
   */
  private Domain failErrors(ExprTypes types, Statement.Fail thrown, Map<String, Domain> caught) {
    if (thrown.value() instanceof Expr.VarUse use && caught.containsKey(use.name())) {
      return caught.get(use.name());
    }
    TypeRef type = types.typeOf(thrown.value());
    if (type == null) {
      return Domain.EMPTY;
    }
    ModelDef model = table.model(type.name());
    if (model == null || !model.isError()) {
      return Domain.EMPTY; // reported by ErrorValidator
    }
    return model.isUnion() ? Domain.of(table.variantsOf(model)) : Domain.of(List.of(type.name()));
  }

  /** For each error catch-all's binding, the errors it takes: those the arms before it did not. */
  private Map<String, Domain> caughtByCatchAlls(VajramFile file) {
    Map<String, Domain> caught = new HashMap<>();
    forEachExpr(
        file,
        expr -> {
          if (expr instanceof Expr.If conditional && conditional.isHandle()) {
            Domain remaining = valueDomain(file, conditional.subject());
            for (Expr.IfArm arm : conditional.arms()) {
              if (arm.kind() != Expr.ArmKind.ERROR) {
                continue;
              }
              if (arm.isCatchAll()) {
                if (arm.binding() != null) {
                  caught.put(arm.binding(), remaining);
                }
              } else {
                remaining = remaining.minus(resolve(List.of(arm.variant())).errors());
              }
            }
          }
        });
    return caught;
  }

  private static boolean handlesErrors(TypeRef type) {
    return type.errable()
        || ("Call".equals(type.name())
            && type.typeArgs().size() == 2
            && type.typeArgs().get(1).errable());
  }

  // ---- Checks ----

  /** Every name in a written domain is an error model that may be listed. */
  private void checkWrittenDomains() {
    for (VajramFile file : files) {
      SourceLocation location = file.vajram().location();
      checkNames(file.vajram().outputType(), location);
      for (InputDecl input : file.vajram().inputs()) {
        checkNames(input.type(), location);
        if (input.type().domain() != null
            && input.type().domain().kind() == ErrDomain.Kind.INFERRED) {
          diagnostics.error(
              location,
              "Input '"
                  + input.name()
                  + "' cannot infer its domain ('<_>'): write the errors it accepts, '<>' or"
                  + " '<err>'");
        }
      }
      for (ComputedFacet facet : file.vajram().computedFacets()) {
        if (facet instanceof Field field) {
          checkNames(field.type(), field.location());
        } else if (facet instanceof Dependency dependency) {
          checkNames(dependency.type(), dependency.location());
        }
      }
    }
    for (ModelFile file : table.models()) {
      for (ModelDef.FieldDecl field : file.model().fields()) {
        checkNames(field.type(), field.location());
        if (field.type().domain() != null
            && field.type().domain().kind() == ErrDomain.Kind.INFERRED) {
          diagnostics.error(
              field.location(),
              "Field '"
                  + field.name()
                  + "' of model '"
                  + file.model().name()
                  + "' cannot infer its domain ('<_>'): a model can be built anywhere. Write the"
                  + " errors it holds, or '<err>'");
        }
      }
    }
  }

  private void checkNames(TypeRef type, SourceLocation location) {
    ErrDomain written = type.domain();
    if (written != null && written.kind() == ErrDomain.Kind.CLOSED) {
      for (String name : written.names()) {
        ModelDef model = table.model(name);
        if (model == null || !model.isError()) {
          diagnostics.error(
              location,
              "'"
                  + name
                  + "' in domain "
                  + written.describe()
                  + " is not an error model: declare it with 'err'");
        } else if (SymbolTable.isNonlocalError(name)) {
          diagnostics.error(
              location,
              "'"
                  + name
                  + "' is a nonlocal error: it is never listed in a domain, and handling it is"
                  + " optional");
        }
      }
    }
    type.typeArgs().forEach(argument -> checkNames(argument, location));
  }

  private void check(VajramFile file) {
    forEachExprWithLocation(
        file,
        (expr, location) -> {
          if (expr instanceof Expr.If conditional && conditional.isHandle()) {
            checkHandle(file, conditional, location);
          }
        });
    checkOutput(file);
    checkDependencies(file);
    checkFlows(file);
  }

  /**
   * Against the subject's domain: an error arm can match (its subject can fail with it, or it is
   * nonlocal) and is not covered by an earlier arm; and {@code else} is written exactly when the
   * arms do not cover the value, every error of the domain and {@code nil}.
   */
  private void checkHandle(VajramFile file, Expr.If conditional, SourceLocation location) {
    Domain domain = valueDomain(file, conditional.subject());
    String subject =
        conditional.subject() instanceof Expr.VarUse use ? use.name() + "?" : "the subject";
    boolean value = false;
    boolean nil = false;
    boolean errorCatchAll = false;
    Set<String> named = new LinkedHashSet<>();
    for (Expr.IfArm arm : conditional.arms()) {
      switch (arm.kind()) {
        case VALUE -> value = true;
        case NIL -> nil = true;
        case ERROR -> {
          if (arm.isCatchAll()) {
            if (!domain.open && named.containsAll(domain.errors)) {
              diagnostics.error(
                  location,
                  "The catch-all error arm can never match: the arms before it already take every"
                      + " error of "
                      + subject
                      + " "
                      + domain.describe()
                      + " (nonlocal errors are taken only by arms that name them)");
            }
            errorCatchAll = true;
            continue;
          }
          ModelDef model = table.model(arm.variant());
          if (model == null || !model.isError()) {
            continue; // reported by ConditionalValidator
          }
          Set<String> matched = new LinkedHashSet<>(resolve(List.of(arm.variant())).errors());
          boolean nonlocal = matched.stream().allMatch(SymbolTable::isNonlocalError);
          if (!nonlocal && !domain.open && matched.stream().noneMatch(domain.errors::contains)) {
            diagnostics.error(
                location,
                "The arm for '"
                    + arm.variant()
                    + "' can never match: "
                    + subject
                    + " cannot fail with it (its domain is "
                    + domain.describe()
                    + ")");
          } else if (named.containsAll(matched)) {
            diagnostics.error(
                location,
                "The arm for '"
                    + arm.variant()
                    + "' can never match: earlier arms already take it");
          }
          named.addAll(matched);
        }
      }
    }
    boolean errors = errorCatchAll || (!domain.open && named.containsAll(domain.errors));
    boolean exhaustive = value && nil && errors;
    if (exhaustive && conditional.elseBlock() != null) {
      diagnostics.error(
          location,
          "The 'else' block can never run: the arms already cover the value, every error of "
              + subject
              + " "
              + domain.describe()
              + " and nil, so leave it out");
    } else if (!exhaustive && conditional.elseBlock() == null) {
      List<String> missing = new ArrayList<>();
      if (!value) {
        missing.add("the value");
      }
      if (!errors) {
        missing.add(
            domain.open
                ? "any error (its domain is open: add a catch-all, 'e)')"
                : "error(s) " + Domain.of(named).missingFrom(domain));
      }
      if (!nil) {
        missing.add("nil");
      }
      diagnostics.error(
          location,
          "This 'if' over "
              + subject
              + " does not cover "
              + String.join(", ", missing)
              + ": add arms for them, or an 'else' block");
    }
  }

  /** A written (or implied) output domain holds every body error. */
  private void checkOutput(VajramFile file) {
    if (!table.isErrable(file)) {
      return;
    }
    TypeRef output = file.vajram().outputType();
    ErrDomain written = output.domain();
    Completion completion = table.completionOf(file);
    Domain body = bodies.getOrDefault(file.vajram().name(), Domain.EMPTY);
    String name = file.vajram().name();
    if (written == null && isPublic(file) && completion != Completion.NOW) {
      diagnostics.error(
          file.vajram().location(),
          "Public vajram '"
              + name
              + "' must declare its error domain: write ': "
              + output.name()
              + (completion == Completion.LATER ? "~~" : "~")
              + "<...>' with the errors its body raises"
              + (body.open || body.errors.isEmpty() ? "" : " (" + body.describe() + ")")
              + ", '<>' for none, '<err>' for any, or '<_>' to publish what it infers");
      return;
    }
    Domain declared;
    if (written == null) {
      if (!isPublic(file)) {
        return; // inferred
      }
      declared = Domain.EMPTY; // a public now vajram's bare `T?`: a value or nil
    } else if (written.kind() == ErrDomain.Kind.INFERRED || written.kind() == ErrDomain.Kind.OPEN) {
      return;
    } else {
      declared = writtenOr(output, Domain.EMPTY);
    }
    if (!declared.covers(body)) {
      diagnostics.error(
          file.vajram().location(),
          "Vajram '"
              + name
              + "' can fail with "
              + declared.missingFrom(body)
              + ", which its domain "
              + (written == null
                  ? "(a bare '" + output.name() + "?' on a public now vajram means '<>')"
                  : written.describe())
              + " does not hold: handle "
              + (body.open ? "them" : "it")
              + ", or declare "
              + (body.open ? "'<err>'" : "it"));
    }
  }

  /** A domain written on a dependency facet holds the callee's. */
  private void checkDependencies(VajramFile file) {
    for (ComputedFacet facet : file.vajram().computedFacets()) {
      if (!(facet instanceof Dependency dependency)) {
        continue;
      }
      TypeRef type = dependency.type();
      TypeRef held =
          "Call".equals(type.name()) && type.typeArgs().size() == 2 ? type.typeArgs().get(1) : type;
      if (!held.errable() || held.domain() == null) {
        continue;
      }
      Domain callee = calleeDomain(file, dependency.invocation().vajramName());
      Domain declared = writtenOr(held, callee);
      if (!declared.covers(callee)) {
        diagnostics.error(
            dependency.location(),
            "Dependency '"
                + dependency.name()
                + "' declares domain "
                + held.domain().describe()
                + ", but '"
                + dependency.invocation().vajramName()
                + "' can also fail with "
                + declared.missingFrom(callee));
      }
    }
  }

  /** Values passed to inputs and stored in model fields fit their (by default empty) domains. */
  private void checkFlows(VajramFile file) {
    for (ComputedFacet facet : file.vajram().computedFacets()) {
      if (facet instanceof Dependency dependency) {
        checkResolvers(file, dependency.invocation(), dependency.location());
      }
    }
    if (file.vajram().outputBlock() instanceof OutputBlock.Delegate delegate) {
      checkResolvers(file, delegate.invocation(), file.vajram().location());
    }
    forEachExprWithLocation(
        file,
        (expr, location) -> {
          if (expr instanceof Expr.NewModel created) {
            checkNewModel(file, created, location);
          }
        });
  }

  private void checkResolvers(
      VajramFile file, DependencyInvocation invocation, SourceLocation location) {
    VajramFile callee = table.lookup(invocation.vajramName());
    if (callee == null) {
      return;
    }
    for (DepInputResolver resolver : invocation.resolvers()) {
      if (!(resolver instanceof DepInputResolver.Stat stat)
          || stat.targetInputs().size() != stat.values().size()) {
        continue;
      }
      for (int i = 0; i < stat.values().size(); i++) {
        String target = stat.targetInputs().get(i);
        InputDecl input =
            callee.vajram().inputs().stream()
                .filter(candidate -> candidate.name().equals(target))
                .findFirst()
                .orElse(null);
        if (input == null || !input.type().errable()) {
          continue;
        }
        Domain value = valueDomain(file, stat.values().get(i));
        Domain accepted = writtenOr(input.type(), Domain.EMPTY);
        if (!accepted.covers(value)) {
          diagnostics.error(
              location,
              "Input '"
                  + target
                  + "' of '"
                  + callee.vajram().name()
                  + "' accepts "
                  + describeAccepted(input.type())
                  + ", but the value passed can fail with "
                  + accepted.missingFrom(value)
                  + ": handle the error first, or declare the input '"
                  + input.type().name()
                  + "?<...>'");
        }
      }
    }
  }

  private void checkNewModel(VajramFile file, Expr.NewModel created, SourceLocation location) {
    ModelDef model = table.model(created.name());
    if (model == null) {
      return;
    }
    for (Expr.NewModel.Argument argument : created.arguments()) {
      ModelDef.FieldDecl field =
          model.fields().stream()
              .filter(candidate -> candidate.name().equals(argument.name()))
              .findFirst()
              .orElse(null);
      if (field == null || !field.type().errable()) {
        continue;
      }
      Domain value = valueDomain(file, argument.value());
      Domain held = writtenOr(field.type(), Domain.EMPTY);
      if (!held.covers(value)) {
        diagnostics.error(
            location,
            "Field '"
                + field.name()
                + "' of model '"
                + model.name()
                + "' holds "
                + describeAccepted(field.type())
                + ", but the value stored can fail with "
                + held.missingFrom(value)
                + ": handle the error first, or declare the field '"
                + field.type().name()
                + "?<...>'");
      }
    }
  }

  private static String describeAccepted(TypeRef type) {
    return type.domain() == null
        ? "a value or nil, no errors ('" + type.name() + "?' means '" + type.name() + "?<>')"
        : "errors " + type.domain().describe();
  }

  /** The errors a value read from a name can hold; empty for anything else Keka cannot trace. */
  private Domain valueDomain(VajramFile file, Expr value) {
    if (!(value instanceof Expr.VarUse use)) {
      return Domain.EMPTY;
    }
    for (InputDecl input : file.vajram().inputs()) {
      if (input.name().equals(use.name())) {
        return input.type().errable() ? writtenOr(input.type(), Domain.EMPTY) : Domain.EMPTY;
      }
    }
    for (ComputedFacet facet : file.vajram().computedFacets()) {
      if (facet instanceof Dependency dependency && dependency.name().equals(use.name())) {
        return dependency.type().errable()
            ? writtenOr(dependency.type(), calleeDomain(file, dependency.invocation().vajramName()))
            : Domain.EMPTY;
      }
      if (facet instanceof Field field && field.name().equals(use.name())) {
        if (!field.type().errable()) {
          return Domain.EMPTY;
        }
        ExprTypes types = new ExprTypes(table, file);
        Domain[] inferred = {Domain.EMPTY};
        Set<Expr> none = Collections.emptySet();
        Set<Expr.FuncChain> methodChains = Collections.newSetFromMap(new IdentityHashMap<>());
        ExprWalker.walk(
            field.value(),
            expr -> {
              if (expr instanceof Expr.ChainedCall chained) {
                methodChains.add(chained.call());
              }
            });
        ExprWalker.walk(
            field.value(),
            expr ->
                inferred[0] = inferred[0].plus(exprErrors(file, types, expr, none, methodChains)));
        return writtenOr(field.type(), inferred[0]);
      }
    }
    return Domain.EMPTY;
  }

  // ---- Traversal ----

  private static void forEachExpr(VajramFile file, Consumer<Expr> visitor) {
    forEachExprWithLocation(file, (expr, location) -> visitor.accept(expr));
  }

  /**
   * Every expression of the vajram, except those in lambda bodies: a lambda runs where it is
   * called, so its errors are its own (see LambdaValidator), not the vajram's.
   */
  private static void forEachExprWithLocation(
      VajramFile file, java.util.function.BiConsumer<Expr, SourceLocation> outer) {
    Set<Expr> insideLambdas = ExprWalker.insideLambdas(file.vajram());
    java.util.function.BiConsumer<Expr, SourceLocation> visitor =
        (expr, location) -> {
          if (!insideLambdas.contains(expr)) {
            outer.accept(expr, location);
          }
        };
    for (ComputedFacet facet : file.vajram().computedFacets()) {
      if (facet instanceof Field field) {
        ExprWalker.walk(field.value(), expr -> visitor.accept(expr, field.location()));
      } else if (facet instanceof Dependency dependency) {
        ExprWalker.walk(
            dependency.invocation(), expr -> visitor.accept(expr, dependency.location()));
      }
    }
    SourceLocation location = file.vajram().location();
    if (file.vajram().outputBlock() instanceof OutputBlock.Logic logic) {
      ExprWalker.walk(logic.body(), expr -> visitor.accept(expr, location));
    } else if (file.vajram().outputBlock() instanceof OutputBlock.Delegate delegate) {
      ExprWalker.walk(delegate.invocation(), expr -> visitor.accept(expr, location));
    }
  }

  /** Every {@code err} statement: in the output block and in the blocks of any {@code if}. */
  private static void forEachFail(VajramFile file, Consumer<Statement.Fail> visitor) {
    List<LogicBlock> blocks = new ArrayList<>();
    forEachExpr(
        file,
        expr -> {
          if (expr instanceof Expr.If conditional) {
            conditional.arms().forEach(arm -> blocks.add(arm.block()));
            if (conditional.elseBlock() != null) {
              blocks.add(conditional.elseBlock());
            }
          }
        });
    if (file.vajram().outputBlock() instanceof OutputBlock.Logic logic) {
      blocks.add(logic.body());
    }
    for (LogicBlock block : blocks) {
      for (Statement statement : block.statements()) {
        if (statement instanceof Statement.Fail thrown) {
          visitor.accept(thrown);
        }
      }
    }
  }
}
