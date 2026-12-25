package com.flipkart.krystal.lattice.core;

import static com.flipkart.krystal.lattice.core.execution.ThreadingStrategy.POOLED_NATIVE_THREAD_PER_REQUEST;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.flipkart.krystal.data.Errable;
import com.flipkart.krystal.lattice.core.di.DependencyInjectionFramework;
import com.flipkart.krystal.lattice.core.di.InjectionValueProvider;
import com.flipkart.krystal.lattice.core.doping.Dopant;
import com.flipkart.krystal.lattice.core.execution.ThreadingStrategyConfig;
import com.flipkart.krystal.lattice.core.execution.ThreadingStrategySpec;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class LatticeApplicationTest {
  private static final LatticeAppBootstrap BOOTSTRAP =
      new LatticeAppBootstrap(
          ThreadingStrategySpec.builder()
              .threadingStrategy(POOLED_NATIVE_THREAD_PER_REQUEST)
              ._buildSpec());

  private final List<String> events = new ArrayList<>();

  @Test
  void start_startsDopantsInOrderAndDoesNotWaitForExit() throws Exception {
    new TestApp(new TestDopant("a", 0), new TestDopant("b", 0)).start("x", "y");
    assertThat(events).containsExactly("start a [x, y]", "start b [x, y]");
  }

  @Test
  void run_startsDopantsAndWaitsForExitInReverseOrder() throws Exception {
    int exitCode =
        new TestApp(new TestDopant("a", 3), new TestDopant("b", 5)).run(new String[] {"x"});
    assertThat(events).containsExactly("start a [x]", "start b [x]", "exit b", "exit a");
    assertThat(exitCode).isEqualTo(5);
  }

  @Test
  void run_afterStart_doesNotStartDopantsAgain() throws Exception {
    TestApp app = new TestApp(new TestDopant("a", 0));
    app.start("x");
    app.run(new String[] {"x"});
    assertThat(events).containsExactly("start a [x]", "exit a");
  }

  @Test
  void start_configFileInArgs_isReadWhenDopantsAreCreated() throws Exception {
    TestApp app = new TestApp();
    app.start("-l", "test_lattice_config.yaml");
    assertThat(app.configSeenByDopants.configsByDopantType().values())
        .containsExactly(new ThreadingStrategyConfig(7));
  }

  @Test
  void start_noConfigFile_configIsEmpty() throws Exception {
    TestApp app = new TestApp();
    app.start();
    assertThat(app.configSeenByDopants.configsByDopantType()).isEmpty();
  }

  @Test
  void start_unknownConfigFile_fails() {
    assertThatThrownBy(() -> new TestApp().start("-l", "no_such_file.yaml"))
        .hasStackTraceContaining(
            "Lattice config file 'no_such_file.yaml' not found in the classpath");
  }

  /** Like a real application, reads the config while its dopants are being created. */
  private final class TestApp extends LatticeApplication {
    private final LatticeDopantSet dopants;
    private LatticeAppConfig configSeenByDopants;

    private TestApp(Dopant... dopants) {
      this.dopants = new LatticeDopantSet(dopants);
    }

    @Override
    public DependencyInjectionFramework getDependencyInjector() {
      InjectionValueProvider values = mock(InjectionValueProvider.class);
      when(values.getInstance(any()))
          .thenAnswer(
              _i -> {
                configSeenByDopants = loadConfig(BOOTSTRAP);
                return Errable.withValue(dopants);
              });
      DependencyInjectionFramework framework = mock(DependencyInjectionFramework.class);
      when(framework.getValueProvider()).thenReturn(values);
      return framework;
    }
  }

  private final class TestDopant implements Dopant {
    private final String name;
    private final int exitCode;

    private TestDopant(String name, int exitCode) {
      this.name = name;
      this.exitCode = exitCode;
    }

    @Override
    public void start(String... commandLineArgs) {
      events.add("start " + name + " " + List.of(commandLineArgs));
    }

    @Override
    public int tryApplicationExit() {
      events.add("exit " + name);
      return exitCode;
    }
  }
}
