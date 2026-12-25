package com.flipkart.krystal.lattice.samples.rest.json.quarkus.sampleRestService;

import static org.assertj.core.api.Assertions.assertThat;

import com.flipkart.krystal.krystex.KrystexGraph;
import com.flipkart.krystal.lattice.core.LatticeAppConfig;
import com.flipkart.krystal.lattice.core.execution.ThreadingStrategyConfig;
import com.flipkart.krystal.lattice.samples.rest.json.quarkus.sampleRestService.QuarkusStartupE2eTest.ConfigFileProfile;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Map;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.Test;

/**
 * Tests that the application is ready, with the config of its command line, before its port opens.
 */
@QuarkusTest
@TestProfile(ConfigFileProfile.class)
class QuarkusStartupE2eTest {
  @Inject StartupObserver startupObserver;

  @ConfigProperty(name = "quarkus.http.test-port")
  int port;

  @Test
  void graphIsBuiltWithConfigFileBeforePortOpens() throws IOException {
    assertThat(startupObserver.graphSize).isPositive();
    assertThat(startupObserver.config).isEqualTo(new ThreadingStrategyConfig(7));
    assertThat(startupObserver.portWasOpen).isFalse();
    assertThat(isOpen(port)).isTrue();
  }

  private static boolean isOpen(int port) throws IOException {
    try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
      return socket.isConnected();
    } catch (ConnectException e) {
      return false;
    }
  }

  public static class ConfigFileProfile implements QuarkusTestProfile {
    @Override
    public String[] commandLineParameters() {
      return new String[] {"-l", "test_app_config.yaml"};
    }

    /** The observer below needs to know the port before Quarkus opens it. */
    @Override
    public Map<String, String> getConfigOverrides() {
      try (ServerSocket freePort = new ServerSocket(0)) {
        return Map.of("quarkus.http.test-port", String.valueOf(freePort.getLocalPort()));
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
  }

  /**
   * Uses the graph during startup, as an application does which prepares itself for requests. A
   * singleton, because the fields of an application scoped bean cannot be read through its proxy.
   */
  @Singleton
  static class StartupObserver {
    int graphSize;
    Object config;
    boolean portWasOpen;

    void observe(
        @Observes StartupEvent event,
        KrystexGraph graph,
        LatticeAppConfig latticeAppConfig,
        @ConfigProperty(name = "quarkus.http.test-port") int port)
        throws IOException {
      graphSize = graph.vajramGraph().vajramDefinitions().size();
      config = latticeAppConfig.configsByDopantType().get("krystal.lattice.threadingStrategy");
      portWasOpen = port != 0 && isOpen(port);
    }
  }
}
