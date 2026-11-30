package com.flipkart.krystal.krystex;

import static com.flipkart.krystal.core.VajramID.vajramID;
import static com.flipkart.krystal.except.KrystalCompletionException.wrapAsCompletionException;
import static com.flipkart.krystal.facets.resolution.ResolverCommand.skip;
import static com.flipkart.krystal.model.IfAbsent.IfAbsentThen.FAIL;
import static com.flipkart.krystal.tags.ElementTags.detectConflictingAnnotation;
import static com.flipkart.krystal.tags.ElementTags.emptyTags;
import static com.flipkart.krystal.tags.ElementTags.resolveTagConflicts;
import static com.flipkart.krystal.vajram.facets.FacetValidation.validateMandatoryFacet;
import static com.flipkart.krystal.vajram.utils.VajramLoader.loadVajrams;
import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.common.collect.ImmutableSet.toImmutableSet;

import com.flipkart.krystal.core.VajramID;
import com.flipkart.krystal.data.Errable;
import com.flipkart.krystal.data.ExecutionItem;
import com.flipkart.krystal.data.FacetValue;
import com.flipkart.krystal.data.FacetValue.SingleFacetValue;
import com.flipkart.krystal.data.FacetValues;
import com.flipkart.krystal.data.Failure;
import com.flipkart.krystal.data.FanoutDepResponses;
import com.flipkart.krystal.data.NonNil;
import com.flipkart.krystal.data.Request;
import com.flipkart.krystal.data.RequestResponse;
import com.flipkart.krystal.facets.BasicFacetInfo;
import com.flipkart.krystal.facets.Dependency;
import com.flipkart.krystal.facets.Facet;
import com.flipkart.krystal.facets.resolution.ResolverCommand;
import com.flipkart.krystal.facets.resolution.ResolverDefinition;
import com.flipkart.krystal.krystex.kryon.DependentChain;
import com.flipkart.krystal.krystex.kryon.KryonDefinitionRegistry;
import com.flipkart.krystal.krystex.kryon.KryonLogicId;
import com.flipkart.krystal.krystex.kryon.VajramKryonDefinition;
import com.flipkart.krystal.krystex.resolution.CreateNewRequest;
import com.flipkart.krystal.krystex.resolution.Resolver;
import com.flipkart.krystal.krystex.resolution.ResolverLogic;
import com.flipkart.krystal.model.IfAbsent;
import com.flipkart.krystal.tags.ElementTags;
import com.flipkart.krystal.tags.ElementTags.ConflictResponse;
import com.flipkart.krystal.vajram.IOVajramDef;
import com.flipkart.krystal.vajram.VajramDef;
import com.flipkart.krystal.vajram.VajramDefRoot;
import com.flipkart.krystal.vajram.exception.MandatoryFacetMissingException;
import com.flipkart.krystal.vajram.exception.MandatoryFacetsMissingException;
import com.flipkart.krystal.vajram.exception.VajramDefinitionException;
import com.flipkart.krystal.vajram.exec.VajramDefinition;
import com.flipkart.krystal.vajram.facets.resolution.FanoutInputResolver;
import com.flipkart.krystal.vajram.facets.resolution.InputResolver;
import com.flipkart.krystal.vajram.facets.resolution.One2OneInputResolver;
import com.flipkart.krystal.vajram.facets.specs.DependencySpec;
import com.flipkart.krystal.vajram.facets.specs.FacetSpec;
import com.google.common.collect.ImmutableCollection;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

/** The graph encompassing all registered vajrams along with inter-vajram dependencies. */
@Slf4j
public final class VajramGraph {

  private static final AtomicInteger NEXT_VERSION = new AtomicInteger(0);

  @Getter private final KryonDefinitionRegistry kryonDefinitionRegistry;

  @Getter private final int version;

  private final LogicDefRegistryDecorator logicRegistryDecorator;

  private final ImmutableMap<VajramID, VajramDefinition> vajramDefinitions;
  private final ImmutableMap<Class<? extends VajramDefRoot>, VajramDefinition> definitionByDefType;
  private final ImmutableMap<Class<? extends Request<?>>, VajramDefinition> definitionByReqType;

  private final ConcurrentMap<Class<?>, Object> customMetadata = new ConcurrentHashMap<>();

  /**
   * Maps every vajramId to its corresponding kryonId all of whose dependencies have also been
   * loaded recursively. The mapped kryon id represents the complete executable sub-graph of the
   * vajram.
   */
  private final Set<VajramID> vajramExecutables =
      Collections.synchronizedSet(new LinkedHashSet<>());

  private final boolean ignoreMissingDependencies;

  /**
   * @param packagePrefixes Load all vajrams within these packages and their sub-packages
   * @param classes Load all this classes
   * @param ignoreMissingDependencies if a vajram's dependency is missing, don't throw an error
   *     while loading the graph. Throw an error during vajram execution instead (if the dependency
   *     is invoked).
   */
  @lombok.Builder
  private VajramGraph(
      Set<String> packagePrefixes,
      Set<Class<? extends VajramDefRoot>> classes,
      boolean ignoreMissingDependencies) {
    this.version = NEXT_VERSION.getAndIncrement();
    this.ignoreMissingDependencies = ignoreMissingDependencies;
    LogicDefinitionRegistry logicDefinitionRegistry = new LogicDefinitionRegistry();
    this.kryonDefinitionRegistry = new KryonDefinitionRegistry(logicDefinitionRegistry);
    this.logicRegistryDecorator = new LogicDefRegistryDecorator(logicDefinitionRegistry);

    Map<VajramID, VajramDefinition> vajramDefinitions = new LinkedHashMap<>();
    Map<Class<? extends VajramDefRoot>, VajramDefinition> definitionByDefType =
        new LinkedHashMap<>();
    Map<Class<? extends Request<?>>, VajramDefinition> definitionByReqType = new LinkedHashMap<>();
    for (VajramDefRoot<Object> vajramDef : loadVajrams(packagePrefixes, classes)) {
      registerVajram(vajramDef, vajramDefinitions, definitionByDefType, definitionByReqType);
    }
    this.vajramDefinitions = ImmutableMap.copyOf(vajramDefinitions);
    this.definitionByDefType = ImmutableMap.copyOf(definitionByDefType);
    this.definitionByReqType = ImmutableMap.copyOf(definitionByReqType);
    loadKryons();
  }

  public ImmutableMap<VajramID, VajramDefinition> vajramDefinitions() {
    return ImmutableMap.copyOf(vajramDefinitions);
  }

  /**
   * Returns a new {@link DependentChain} representing the given strings which are passed in trigger
   * order (from [Start] to immediate dependant.)
   *
   * @param firstVajramId The first vajram/kryon in the DependantChain
   * @param firstDependency The dependency of the first vajram/kryon in the DependencyChain
   * @param subsequentDependencies an array representing the dependency names in the DependantChain
   *     in trigger order
   */
  public DependentChain computeDependentChain(
      String firstVajramId, Dependency firstDependency, Dependency... subsequentDependencies) {
    DependentChain currentDepChain =
        kryonDefinitionRegistry
            .getDependentChainsStart()
            .extend(vajramID(firstVajramId), firstDependency);
    for (Dependency dependency : subsequentDependencies) {
      currentDepChain = currentDepChain.extend(dependency.ofVajramID(), dependency);
    }
    return currentDepChain;
  }

  /**
   * A convenience method for clients to compute a cached metadata object which derives data from
   * this vajram Graph.
   *
   * @param clazz The class representing the type of the metadata object
   * @param computer A function which computes the metadata from this vajram graph. This function is
   *     only called once for the lifecycle of this vajram graph and is then cached. This means that
   *     this function should compute values which are valid throughout the lifecycle of this vajram
   *     graph.
   * @param <T> The type of the metadata object
   */
  @SuppressWarnings("unchecked")
  public <T> T getCustomMetadata(Class<T> clazz, Supplier<@NonNull T> computer) {
    return (T) customMetadata.computeIfAbsent(clazz, _c -> computer.get());
  }

  /**
   * Registers vajrams that need to be executed at a later point. This is a necessary step for
   * vajram execution.
   *
   * @param vajramDef The vajram to be registered for future execution.
   * @param vajramDefinitions
   * @param definitionByDefType
   * @param definitionByReqType
   * @return the {@link VajramDefinition} corresponding to the registered vajram
   */
  private static VajramDefinition registerVajram(
      VajramDefRoot<Object> vajramDef,
      Map<VajramID, VajramDefinition> vajramDefinitions,
      Map<Class<? extends VajramDefRoot>, VajramDefinition> definitionByDefType,
      Map<Class<? extends Request<?>>, VajramDefinition> definitionByReqType) {
    VajramDefinition vajramDefinition = new VajramDefinition(vajramDef);
    VajramID vajramID = vajramDefinition.vajramId();
    VajramDefinition existingDefinition = vajramDefinitions.get(vajramID);
    if (existingDefinition != null) {
      if (existingDefinition.defType().equals(vajramDefinition.defType())) {
        // The same vajram was discovered more than once (e.g. loaded via both a package scan and
        // an explicit class). This is harmless - return the already-registered definition.
        return existingDefinition;
      }
      throw new VajramDefinitionException(
          "Two vajrams cannot share the same vajram id (%s). Vajram ids are derived from the vajram class' simple name, so vajrams %s and %s collide. Rename one of the vajram classes so that their simple names differ."
              .formatted(
                  vajramID, existingDefinition.defType(), vajramDefinition.defType()));
    }
    vajramDefinitions.put(vajramID, vajramDefinition);
    definitionByDefType.putIfAbsent(vajramDefinition.defType(), vajramDefinition);
    definitionByReqType.putIfAbsent(vajramDefinition.reqRootType(), vajramDefinition);
    return vajramDefinition;
  }

  /**
   * If necessary, creates the kryons for the given vajram and, recursively for its dependencies,
   * and returns the {@link VajramID} of the {@link VajramKryonDefinition} corresponding to this
   * vajram.
   *
   * <p>This method should be called once all necessary vajrams have been registered using the
   * {@link #registerVajram(VajramDefRoot, Map, Map, Map)} method. If a dependency of a vajram is
   * not registered before this step, this method will throw an exception.
   */
  private void loadKryons() {
    for (VajramID vajramID : vajramDefinitions.keySet()) {
      loadKryonSubgraph(vajramID, new LinkedHashSet<>());
    }
  }

  private void loadKryonSubgraph(VajramID vajramId, Set<VajramID> loadingInProgress) {
    if (vajramExecutables.contains(vajramId)) {
      // This means the subgraph is already loaded.
      return;
    } else if (loadingInProgress.contains(vajramId)) {
      // This means the subgraph is still being loaded, but there is a cyclic dependency. Just
      // return the vajramId to prevent infinite recursion.
      return;
    }
    // add to loadingInProgress so that this can be used to prevent infinite recursion in the
    // cases where a vajram depends on itself in a cyclic dependency.
    loadingInProgress.add(vajramId);
    VajramDefinition vajramDefinition = getVajramDefinition(vajramId);
    VajramDefRoot<Object> vajramDefRoot = vajramDefinition.def();
    ImmutableSet<? extends Facet> facets = vajramDefinition.facetSpecs();

    LogicDefinition<CreateNewRequest> createNewRequest =
        new LogicDefinition<>(
            new KryonLogicId(vajramId, "%s:newRequest"),
            ImmutableSet.of(),
            emptyTags(),
            vajramDefRoot::newRequestBuilder);
    if (vajramDefinition.isTrait()) {
      kryonDefinitionRegistry.newTraitKryonDefinition(
          vajramId, facets, createNewRequest, vajramDefinition.vajramTags());
    } else if (vajramDefRoot instanceof VajramDef<Object> vajramDef) {
      InputResolverCreationResult inputResolverCreationResult =
          createKryonLogicsForInputResolvers(vajramDefinition);

      createKryonDefinitionsForDependencies(vajramDefinition, loadingInProgress);
      OutputLogicDefinition<?> outputLogicDefinition =
          createKryonOutputLogic(vajramId, vajramDefinition, vajramDef);
      ElementTags resolvedTags = getDerivedDependencyTags(vajramId);
      kryonDefinitionRegistry.newVajramKryonDefinition(
          vajramId,
          facets,
          outputLogicDefinition.kryonLogicId(),
          inputResolverCreationResult.resolversByDefinition(),
          createNewRequest,
          new LogicDefinition<>(
              new KryonLogicId(vajramId, "%s:facetsFromRequest"),
              ImmutableSet.of(),
              emptyTags(),
              vajramDef::facetsFromRequest),
          vajramDef::executeGraph,
          resolvedTags);
    }
    vajramExecutables.add(vajramId);
  }

  private final Map<VajramID, Boolean> tagParsingInProgress = new HashMap<>();
  private final Map<VajramID, ElementTags> derivedTagsByVajram = new HashMap<>();

  private ElementTags getDerivedDependencyTags(VajramID vajramID) {
    if (tagParsingInProgress.getOrDefault(vajramID, false)) {
      return emptyTags();
    }
    if (derivedTagsByVajram.containsKey(vajramID)) {
      return derivedTagsByVajram.get(vajramID);
    }
    tagParsingInProgress.put(vajramID, true);
    try {
      VajramDefinition vajramDefinition = vajramDefinitions.get(vajramID);
      if (vajramDefinition == null) {
        if (ignoreMissingDependencies) {
          return emptyTags();
        } else {
          throw new IllegalStateException("Vajram definition not found for vajramID: " + vajramID);
        }
      }
      List<ElementTags> depVajramTags =
          vajramDefinition.facetSpecs().stream()
              .filter(DependencySpec.class::isInstance)
              .map(obj -> ((DependencySpec) obj))
              .map(DependencySpec::onVajramID)
              .distinct()
              .map(this::getDerivedDependencyTags)
              .map(tags -> tags.filter(ElementTags::isTransitive))
              .toList();
      ElementTags currentTransitiveTags =
          ElementTags.of(
              vajramDefinition.vajramTags().annotations().stream()
                  .filter(ElementTags::isTransitive)
                  .toList());
      ElementTags resolvedTransitiveTags = resolveTagConflicts(depVajramTags);
      @Nullable ConflictResponse conflictingAnnotation =
          detectConflictingAnnotation(currentTransitiveTags, resolvedTransitiveTags);
      if (conflictingAnnotation != null) {
        throw new VajramDefinitionException(
            """
                The annotation %s present on vajram %s has lower precedence than the annotation %s found on one of its \
                transitive dependencies. Please remove the annotation from %s or update the dependency annotation"""
                .formatted(
                    conflictingAnnotation.conflictingAnnotation(),
                    vajramID,
                    conflictingAnnotation.transitiveDepAnnotation(),
                    vajramID));
      }
      ElementTags elementTags =
          resolvedTransitiveTags.mergeTagsWithOverwrite(vajramDefinition.vajramTags());
      derivedTagsByVajram.put(vajramID, elementTags);
      return elementTags;
    } finally {
      tagParsingInProgress.remove(vajramID);
    }
  }

  private InputResolverCreationResult createKryonLogicsForInputResolvers(
      VajramDefinition vajramDefinition) {
    VajramID vajramId = vajramDefinition.vajramId();
    ImmutableSet<FacetSpec> facetDefinitions = vajramDefinition.facetSpecs();

    // Create kryon definitions for all input resolvers defined in this vajram
    ImmutableMap<ResolverDefinition, InputResolver> inputResolvers =
        vajramDefinition.inputResolvers();

    Map<ResolverDefinition, Resolver> resolverDefinitions = new LinkedHashMap<>();
    inputResolvers.forEach(
        (resolverId, inputResolver) -> {
          ResolverDefinition inputResolverDefinition = inputResolver.definition();
          Facet dependency = inputResolverDefinition.target().dependency();
          if (dependency == null) {
            throw new IllegalStateException();
          }
          String depName = dependency.name();

          ImmutableSet<? extends Facet> sources = inputResolver.definition().sources();
          ImmutableCollection<FacetSpec> sourceFacets =
              facetDefinitions.stream().filter(sources::contains).collect(toImmutableList());
          LogicDefinition<ResolverLogic> inputResolverLogic =
              logicRegistryDecorator.newResolverLogic(
                  vajramId,
                  "%s:dep(%s):inputResolver(%s)"
                      .formatted(
                          vajramId,
                          dependency,
                          String.join(
                              ",",
                              inputResolver.definition().target().targetInputs().stream()
                                  .map(BasicFacetInfo::name)
                                  .toList())),
                  sources,
                  (depRequests, facets) -> {
                    ResolverCommand resolverCommand;
                    try {
                      validateMandatory(vajramId, facets, sourceFacets);
                      if (inputResolver instanceof One2OneInputResolver singleInputResolver) {
                        resolverCommand = singleInputResolver.resolve(depRequests, facets);
                      } else if (inputResolver instanceof FanoutInputResolver fanoutInputResolver) {
                        if (depRequests.size() != 1) {
                          throw new IllegalStateException(
                              "The vajram "
                                  + vajramId.id()
                                  + " can have at most one fanout resolver");
                        }
                        resolverCommand = fanoutInputResolver.resolve(depRequests.get(0), facets);
                      } else {
                        throw new UnsupportedOperationException(
                            "Unsupported input resolver type: " + inputResolver);
                      }
                    } catch (Throwable t) {
                      resolverCommand =
                          skip(
                              "Got exception '%s' while executing the resolver of the dependency '%s'"
                                  .formatted(t, depName),
                              t);
                    }
                    return resolverCommand;
                  });
          Resolver resolver =
              new Resolver(inputResolverLogic.kryonLogicId(), inputResolver.definition());
          resolverDefinitions.put(resolver.definition(), resolver);
        });
    return new InputResolverCreationResult(ImmutableMap.copyOf(resolverDefinitions));
  }

  private void validateMandatory(
      VajramID vajramID, FacetValues facetValues, ImmutableCollection<FacetSpec> sourceFacets) {
    Map<Facet, Throwable> missingMandatoryValues = new HashMap<>();
    for (Facet facet : sourceFacets) {
      if (!facet
          .tags()
          .getAnnotationByType(IfAbsent.class)
          .map(ifAbsent -> FAIL.equals(ifAbsent.value()))
          .orElse(false)) {
        continue;
      }
      Facet mandatoryFacet = facet;
      FacetValue facetValue = mandatoryFacet.getFacetValue(facetValues);
      Errable<?> value;
      if (facetValue instanceof SingleFacetValue<?> errableFacetValue) {
        value = errableFacetValue.asErrable();
      } else if (facetValue instanceof FanoutDepResponses<?, ?> fanoutDepResponses) {
        var requestResponsePairs = fanoutDepResponses.requestResponsePairs();
        boolean allAreEmpty = true;
        Failure<?> firstFailure = null;
        for (RequestResponse<?, ?> reqResp : requestResponsePairs) {
          Errable<?> response = reqResp.response();
          if (response instanceof Failure<?> f) {
            firstFailure = f;
          } else if (response instanceof NonNil<?>) {
            allAreEmpty = false;
            break;
          }
        }
        if (allAreEmpty) {
          missingMandatoryValues.put(
              mandatoryFacet,
              new MandatoryFacetMissingException(
                  vajramID.id(),
                  mandatoryFacet.name(),
                  firstFailure == null ? null : firstFailure.error()));
        }
        continue;
      } else {
        continue;
      }
      Optional<Throwable> error = value.errorOpt();
      if (error.isPresent()) {
        missingMandatoryValues.put(mandatoryFacet, error.get());
      } else {
        try {
          validateMandatoryFacet(
              value.valueOpt().orElse(null), vajramID.id(), mandatoryFacet.name());
        } catch (Throwable e) {
          missingMandatoryValues.put(mandatoryFacet, e);
        }
      }
    }
    if (missingMandatoryValues.isEmpty()) {
      return;
    }
    throw new MandatoryFacetsMissingException(vajramID, missingMandatoryValues);
  }

  private OutputLogicDefinition<?> createKryonOutputLogic(
      VajramID vajramID, VajramDefinition vajramDefinition, VajramDef<Object> vajramDef) {
    VajramID vajramId = vajramDefinition.vajramId();
    ImmutableSet<FacetSpec> facetSpecs = vajramDefinition.facetSpecs();
    ImmutableSet<Facet> kryonOutputLogicSources =
        facetSpecs.stream()
            .filter(vajramDefinition.outputLogicSources()::contains)
            .collect(toImmutableSet());
    KryonLogicId outputLogicName = new KryonLogicId(vajramID, "%s:outputLogic".formatted(vajramId));

    // Step 4: Create and register Kryon for the output logic
    OutputLogic<@Nullable Object> outputLogicCode =
        input -> {
          List<ExecutionItem> inputsList = input.executionItems();
          List<ExecutionItem> validInputs = new ArrayList<>(inputsList.size());
          inputsList.forEach(
              inputs -> {
                try {
                  validateMandatory(vajramId, inputs.facetValues(), facetSpecs);
                  validInputs.add(inputs);
                } catch (Throwable e) {
                  inputs.response().completeExceptionally(wrapAsCompletionException(e));
                }
              });
          try {
            vajramDef.execute(input.withExecutionItems(validInputs));
          } catch (Throwable e) {
            validInputs.forEach(
                i -> i.response().completeExceptionally(wrapAsCompletionException(e)));
          }
        };
    return logicRegistryDecorator.newOutputLogic(
        vajramDef instanceof IOVajramDef<?>,
        outputLogicName,
        kryonOutputLogicSources,
        outputLogicCode,
        vajramDefinition.outputLogicTags());
  }

  private void createKryonDefinitionsForDependencies(
      VajramDefinition vajramDefinition, Set<VajramID> loadingInProgress) {
    List<DependencySpec> dependencies = new ArrayList<>();
    for (Facet facet : vajramDefinition.facetSpecs()) {
      if (facet instanceof DependencySpec dependencySpec) {
        dependencies.add(dependencySpec);
      }
    }
    // Create and register sub graphs for dependencies of this vajram
    for (DependencySpec dependency : dependencies) {
      var vajramID = dependency.onVajramID();
      VajramDefinition dependencyVajram = vajramDefinitions.get(vajramID);
      if (dependencyVajram == null) {
        String message = "Unable to find vajram for vajramId " + vajramID;
        if (ignoreMissingDependencies) {
          log.warn(message);
          continue;
        } else {
          throw new VajramDefinitionException(message);
        }
      }
      loadKryonSubgraph(dependencyVajram.vajramId(), loadingInProgress);
    }
  }

  private record InputResolverCreationResult(
      ImmutableMap<ResolverDefinition, Resolver> resolversByDefinition) {}

  public @Nullable VajramDefinition tryGetVajramDefinition(VajramID vajramId) {
    return vajramDefinitions.get(vajramId);
  }

  public VajramDefinition getVajramDefinition(VajramID vajramId) {
    VajramDefinition vajramDefinition = tryGetVajramDefinition(vajramId);
    if (vajramDefinition == null) {
      throw new IllegalArgumentException(
          "Could not find vajram definition for id %s".formatted(vajramId));
    }
    return vajramDefinition;
  }

  public VajramID getVajramIdByVajramDefType(Class<? extends VajramDefRoot<?>> vajramDefClass) {
    VajramDefinition vajramDefinition = definitionByDefType.get(vajramDefClass);
    if (vajramDefinition == null) {
      throw new IllegalArgumentException(
          "Could not find vajram definition for class %s".formatted(vajramDefClass));
    }
    return vajramDefinition.vajramId();
  }

  public VajramID getVajramIdByVajramReqType(Class<? extends Request> vajramReqClass) {
    VajramDefinition vajramDefinition = definitionByReqType.get(vajramReqClass);
    if (vajramDefinition == null) {
      throw new IllegalArgumentException(
          "Could not find vajram definition for request type %s".formatted(vajramReqClass));
    }
    return vajramDefinition.vajramId();
  }

  public Optional<VajramDefinition> tryGetVajramDefinitionByReqType(
      Class<? extends Request> vajramReqClass) {
    return Optional.ofNullable(definitionByReqType.get(vajramReqClass));
  }

  public Optional<Class<? extends Request<?>>> getVajramReqByVajramId(VajramID vajramID) {
    return Optional.ofNullable(vajramDefinitions.get(vajramID)).map(VajramDefinition::reqRootType);
  }

  @SuppressWarnings("MismatchedQueryAndUpdateOfCollection")
  public static final class VajramGraphBuilder {
    private final Set<String> packagePrefixes = new LinkedHashSet<>();
    private final Set<Class<? extends VajramDefRoot>> classes = new LinkedHashSet<>();

    public VajramGraphBuilder loadFromPackage(String packagePrefix) {
      packagePrefixes.add(packagePrefix);
      return this;
    }

    @SafeVarargs
    public final VajramGraphBuilder loadClasses(Class<? extends VajramDefRoot>... classes) {
      this.classes.addAll(Arrays.asList(classes));
      return this;
    }

    /**********************************    MAKE PRIVATE   *****************************************/

    @SuppressWarnings({"UnusedMethod", "UnusedVariable", "unused"})
    // Make this private so that client use loadFromPackage instead.
    private VajramGraphBuilder packagePrefixes(Set<String> packagePrefixes) {
      return this;
    }

    @SuppressWarnings({"UnusedMethod", "UnusedVariable", "unused"})
    // Make this private so that client use loadFromPackage instead.
    private VajramGraphBuilder classes(Set<Class<? extends VajramDefRoot>> packagePrefixes) {
      return this;
    }
  }
}
