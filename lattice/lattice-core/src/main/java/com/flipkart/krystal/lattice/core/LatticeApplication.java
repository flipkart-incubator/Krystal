package com.flipkart.krystal.lattice.core;

import static com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL;
import static java.util.Objects.requireNonNull;

import com.flipkart.krystal.lattice.core.di.DependencyInjectionFramework;
import com.flipkart.krystal.lattice.core.di.InjectionValueProvider;
import com.flipkart.krystal.lattice.core.doping.Dopant;
import com.flipkart.krystal.lattice.core.doping.DopantConfig;
import com.flipkart.krystal.lattice.core.doping.DopantConfig.NoConfiguration;
import com.flipkart.krystal.lattice.core.doping.DopantSpec;
import com.flipkart.krystal.lattice.core.doping.DopantType;
import com.google.common.collect.BiMap;
import com.google.common.collect.HashBiMap;
import com.google.common.collect.ImmutableList;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.cli.CommandLine;
import org.apache.commons.cli.DefaultParser;
import org.apache.commons.cli.Option;
import org.apache.commons.cli.Options;
import org.apache.commons.cli.ParseException;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.jsontype.NamedType;
import tools.jackson.dataformat.yaml.YAMLMapper;
import tools.jackson.datatype.guava.GuavaModule;

/**
 * A lattice application hosts a Krystal graph as a process. As part of the application setup, it
 * allows application owners to add functionality to the graph and control how the graph executes
 * (via {@link Dopant dopants})
 *
 * <p>For example, an application owner might choose to "dope" their application with a "Server
 * Dopant" which exposes some of the hosted vajrams for invocation from outside the application
 * process - thus converting the krystal graph into a web server.
 */
@Slf4j
public abstract class LatticeApplication {

  private @MonotonicNonNull YAMLMapper configMapper;

  private ImmutableList<String> args = ImmutableList.of();

  /** The dopants of this application once all of them have started, null before that. */
  private @MonotonicNonNull List<Dopant> startedDopants;

  public abstract DependencyInjectionFramework getDependencyInjector();

  /**
   * Reads the config, creates all the dopants (and with them the Krystal graph) and starts them.
   * Returns without waiting for the application to end. Does nothing if the application has already
   * started.
   *
   * <p>{@link #run} calls this method. Only a platform which opens its port before it calls {@link
   * #run} needs to call this method itself, before it opens the port. Quarkus is such a platform.
   *
   * @param args the command line arguments of the application. These must be available before the
   *     config is read, because they contain the name of the config file.
   */
  @SuppressWarnings("unchecked")
  public final synchronized void start(String... args) throws Exception {
    if (startedDopants != null) {
      return;
    }
    this.args = ImmutableList.copyOf(args);

    DependencyInjectionFramework dependencyInjectionFramework = getDependencyInjector();

    System.err.println("Lattice app args in APP: " + Arrays.deepToString(args));

    InjectionValueProvider injector = dependencyInjectionFramework.getValueProvider();
    List<Dopant> dopants = injector.getInstance(LatticeDopantSet.class).valueOrThrow().dopants();
    for (Dopant<?, ?> dopant : dopants) {
      dopant.start(args);
    }
    this.startedDopants = dopants;
  }

  /**
   * Starts the application, if it has not already started, and waits for it to end.
   *
   * @return the exit code of the application
   */
  public final int run(String[] args) throws Exception {
    start(args);
    List<Dopant> dopants = requireNonNull(startedDopants);
    var itr = dopants.listIterator(dopants.size());
    int exitCode = 0;
    while (itr.hasPrevious()) {
      int dopantExitCode = itr.previous().tryApplicationExit();
      if (exitCode == 0 && dopantExitCode != 0) {
        exitCode = dopantExitCode;
      }
    }
    return exitCode;
  }

  /**
   * Reads the config from the file named by the command line option {@code -l} (or {@code
   * --lattice_config_file}). The file must be in the classpath. Without this option, the config is
   * empty and every dopant uses its defaults.
   *
   * <p>This method is final so that the command line is the only source of the config.
   *
   * @throws IllegalArgumentException if the file is not in the classpath
   */
  public final LatticeAppConfig loadConfig(LatticeAppBootstrap latticeAppBootstrap) {
    YAMLMapper yamlMapper = getYAMLMapper(latticeAppBootstrap);
    Option latticeConfigFileOption =
        new Option("l", "lattice_config_file", true, "Lattice app config file");
    CommandLine commandLine;
    try {
      commandLine =
          new DefaultParser()
              .parse(new Options().addOption(latticeConfigFileOption), args.toArray(String[]::new));
    } catch (ParseException e) {
      throw new RuntimeException(e);
    }
    String latticeConfigFile = commandLine.getOptionValue(latticeConfigFileOption);
    LatticeAppConfig latticeAppConfig;
    ClassLoader classLoader = requireNonNull(this.getClass().getClassLoader());
    if (latticeConfigFile == null) {
      latticeAppConfig = new LatticeAppConfig();
    } else {
      InputStream configResource = classLoader.getResourceAsStream(latticeConfigFile);
      if (configResource == null) {
        throw new IllegalArgumentException(
            "Lattice config file '" + latticeConfigFile + "' not found in the classpath");
      } else {
        latticeAppConfig = yamlMapper.readValue(configResource, LatticeAppConfig.class);
      }
    }
    return latticeAppConfig;
  }

  private YAMLMapper getYAMLMapper(LatticeAppBootstrap latticeAppBootstrap) {
    if (configMapper == null) {
      configMapper =
          YAMLMapper.builder()
              .addModule(new GuavaModule())
              .changeDefaultPropertyInclusion(incl -> incl.withValueInclusion(NON_NULL))
              .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
              .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
              .disable(SerializationFeature.FAIL_ON_SELF_REFERENCES)
              .registerSubtypes(
                  getConfigTypesByDopantTypes(latticeAppBootstrap.configuredSpecs().values())
                      .entrySet()
                      .stream()
                      .map(e -> new NamedType(e.getValue(), e.getKey()))
                      .toArray(NamedType[]::new))
              .build();
    }
    return configMapper;
  }

  private BiMap<String, Class<? extends DopantConfig>> getConfigTypesByDopantTypes(
      Collection<DopantSpec> allSpecBuilders) {
    BiMap<String, Class<? extends DopantConfig>> configTypesByName = HashBiMap.create();
    for (DopantSpec specBuilder : allSpecBuilders) {
      @SuppressWarnings("unchecked")
      Class<? extends DopantConfig> configurationType = specBuilder._configurationType();
      if (NoConfiguration.class.isAssignableFrom(configurationType)) {
        continue;
      }
      DopantType dopantTypeAnno = configurationType.getAnnotation(DopantType.class);
      if (dopantTypeAnno == null) {
        log.error(
            "Configuration type '{}' of SpecBuilder Type '{}' doesn't have the annotation '{}'. Ignoring this configuration.",
            configurationType,
            specBuilder.getClass(),
            DopantType.class);
      } else {
        String dopantType = dopantTypeAnno.value();
        if (configTypesByName.containsKey(dopantType)) {
          log.error(
              "Dopant type '{}' of config class '{}' clashes with dopant type of config class '{}'. Ignoring this config type",
              dopantType,
              configurationType,
              configTypesByName.get(dopantType));
        } else {
          configTypesByName.put(dopantType, configurationType);
        }
      }
    }
    return configTypesByName;
  }
}
