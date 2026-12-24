package com.flipkart.krystal.keka.samples;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class KekaSamplesTest {

  private static final Path GENERATED_RUST = Path.of("build/generated-rust");

  @BeforeAll
  void buildGeneratedSamples() throws Exception {
    run("cargo", "build");
  }

  @Test
  void helloWorld() throws Exception {
    assertThat(runVajram("helloWorld")).isEqualTo("Hello! World.");
  }

  @Test
  void helloWorld2() throws Exception {
    assertThat(runVajram("helloWorld2", "--name", "Mister"))
        .isEqualTo("Hello again from keka, Mister!");
  }

  @Test
  void sayHelloToFriends() throws Exception {
    assertThat(runVajram("sayHelloToFriends", "--userId", "alice"))
        .isEqualTo("Hello Friends of user-alice! user-alice-friend1, user-alice-friend2");
  }

  @Test
  void modelsCompareByIdentityOrByValue() throws Exception {
    assertThat(runVajram("describeAccount", "--id", "a1")).isEqualTo("ram");
    assertThat(runVajram("sameAccount", "--id", "a1")).isEqualTo("false");
    assertThat(runVajram("sameMoney", "--amountMinor", "5")).isEqualTo("true");
    assertThat(runVajram("differentMoney", "--amountMinor", "5")).isEqualTo("false");
  }

  @Test
  void taggedUnionsAndConditionals() throws Exception {
    assertThat(runVajram("payByCard", "--number", "4242")).isEqualTo("4242");
    assertThat(runVajram("cashAmount", "--amount", "7")).isEqualTo("7");
    assertThat(runVajram("kindsOfTxn", "--amount", "3")).isEqualTo("unknown refund");
    assertThat(runVajram("rectArea", "--width", "2.0", "--height", "3.0")).isEqualTo("6");
    assertThat(runVajram("trustLabel", "--score", "9")).isEqualTo("trusted");
    assertThat(runVajram("trustLabel", "--score", "5")).isEqualTo("known");
    assertThat(runVajram("trustLabel", "--score", "1")).isEqualTo("new");
    assertThat(runVajram("isPublic", "--name", "x")).isEqualTo("true");
    assertThat(runVajram("checkRating", "--rating", "5")).isEqualTo("in range");
    assertThat(runVajram("notCash", "--number", "1")).isEqualTo("not cash, card");
    assertThat(runVajram("cashOrDescription", "--amount", "5", "--kind", "cash"))
        .isEqualTo("cash 5");
    assertThat(runVajram("cashOrDescription", "--amount", "5", "--kind", "card"))
        .isEqualTo("4242");
  }

  @Test
  void errorsAreModels() throws Exception {
    assertThat(runVajram("settingIsForbidden", "--key", "secret")).isEqualTo("true");
    assertThat(runVajram("settingIsForbidden", "--key", "theme")).isEqualTo("false");
    assertThat(runVajram("settingOrFail", "--key", "theme")).isEqualTo("value of theme");
  }

  @Test
  void errorsAreHandledWithIsa() throws Exception {
    assertThat(runVajram("describeSetting", "--key", "secret")).isEqualTo("forbidden: secret");
    assertThat(runVajram("describeSetting", "--key", "theme")).isEqualTo("value of theme");
    assertThat(runVajram("settingOrDefault", "--key", "theme")).isEqualTo("value of theme");
    assertThat(runVajram("settingErrorKind", "--key", "secret")).isEqualTo("forbidden");
    assertThat(runVajram("settingErrorKind", "--key", "theme")).isEqualTo("ok");
  }

  @Test
  void aCatchAllErrorArmCanRaiseTheErrorAgain() throws Exception {
    Process process =
        new ProcessBuilder("target/debug/keka-samples", "settingOrDefault", "--key", "secret")
            .directory(GENERATED_RUST.toFile())
            .redirectErrorStream(true)
            .start();
    String output = new String(process.getInputStream().readAllBytes());
    assertThat(process.waitFor()).as(output).isNotZero();
    assertThat(output).contains("Forbidden { key: \"secret\" }");
  }

  @Test
  void propagatedErrorFailsTheEntryPoint() throws Exception {
    Process process =
        new ProcessBuilder("target/debug/keka-samples", "settingOrFail", "--key", "secret")
            .directory(GENERATED_RUST.toFile())
            .redirectErrorStream(true)
            .start();
    String output = new String(process.getInputStream().readAllBytes());
    assertThat(process.waitFor()).as(output).isNotZero();
    assertThat(output).contains("Forbidden { key: \"secret\" }");
  }

  @Test
  void sameIsPhysicalAndEqIsSemantic() throws Exception {
    assertThat(runVajram("floatSameness", "--zero", "0.0")).isEqualTo("true false true false");
  }

  @Test
  void throwInAnIfFailsTheElement() throws Exception {
    Process process =
        new ProcessBuilder("target/debug/keka-samples", "checkRating", "--rating", "11")
            .directory(GENERATED_RUST.toFile())
            .redirectErrorStream(true)
            .start();
    String output = new String(process.getInputStream().readAllBytes());
    assertThat(process.waitFor()).as(output).isNotZero();
    assertThat(output).contains("OutOfRange { rating: 11 }");
  }

  @Test
  void objectsAreEqualOnlyToThemselves() throws Exception {
    assertThat(runVajram("sameSession", "--user", "ram")).isEqualTo("false");
  }

  @Test
  void explicitlyEndedValueIsBorrowedThenCommitted() throws Exception {
    assertThat(runVajram("transfer", "--account", "acc-1")).isEqualTo("tx-1 on acc-1");
  }

  @Test
  void operators() throws Exception {
    assertThat(runVajram("isValidConfidence", "--confidence", "7")).isEqualTo("true");
    assertThat(runVajram("isValidConfidence", "--confidence", "11")).isEqualTo("false");
    assertThat(runVajram("differs", "--a", "1", "--b", "2")).isEqualTo("true");
    assertThat(runVajram("scaledWeight", "--trust", "7", "--scale", "3")).isEqualTo("2");
    assertThat(runVajram("safeRatio", "--total", "10", "--count", "0")).isEqualTo("0");
    assertThat(runVajram("safeRatio", "--total", "10", "--count", "3")).isEqualTo("3");
    assertThat(runVajram("brierScore")).isEqualTo("0.0625");
    assertThat(runVajram("circleWeight", "--trustProduct", "47.0")).isEqualTo("5");
    assertThat(runVajram("circleWeight", "--trustProduct", "3.0")).isEqualTo("1");
    assertThat(runVajram("clampedIsValid", "--rating", "0")).isEqualTo("false");
    assertThat(runVajram("clampedIsValid", "--rating", "15")).isEqualTo("true");
  }

  @Test
  void errableModelFieldsHoldNilOrAValue() throws Exception {
    assertThat(runVajram("nicknameIsNil", "--id", "a1")).isEqualTo("true");
    assertThat(runVajram("nicknameIsSet", "--id", "a1")).isEqualTo("true");
  }

  @Test
  void errableAsyncCalleeYieldsPerInputResults() throws Exception {
    assertThat(runVajram("checkErrors", "--input", "x")).isEqualTo("true");
    assertThat(runVajram("checkErrorsInFanout", "--input", "x")).isEqualTo("true");
    assertThat(runVajram("checkNoErrorsInFanout", "--input", "x")).isEqualTo("true");
    assertThat(runVajram("checkSingleCall", "--input", "x")).isEqualTo("true");
  }

  @Test
  void failureIsLimitedToItsOwnElementOfAFanout() throws Exception {
    Path file = Files.createTempFile("vajram-partial-failure-", ".txt");
    try {
      Files.writeString(file, "hello");
      assertThat(runVajram("checkPartialFailure", "--path", file.toString())).isEqualTo("true");
      // Plain `string...`: the failed element is dropped, the input still succeeds.
      assertThat(runVajram("readAvailable", "--path", file.toString())).isEqualTo("hello");
      // `Call<_, string>`: the surviving pair still names the request it answers.
      assertThat(runVajram("checkCallPairing", "--path", file.toString())).isEqualTo("true");
    } finally {
      Files.deleteIfExists(file);
    }
  }

  @Test
  void headFile() throws Exception {
    Path file = Files.createTempFile("vajram-head-file-", ".txt");
    try {
      Files.writeString(file, "hello cafe");
      assertThat(runVajram("headFile", "--numChars", "5", "--filePath", file.toString()))
          .isEqualTo("hello");
    } finally {
      Files.deleteIfExists(file);
    }
  }

  @Test
  void multiHeadFiles() throws Exception {
    Path file = Files.createTempFile("vajram-multi-head-", ".txt");
    try {
      Files.writeString(file, "hello cafe");
      assertThat(
              runVajram("multiHeadFiles", "--separator", "|", "--filePath", file.toString()))
          .isEqualTo("hello cafe|hello cafe");
    } finally {
      Files.deleteIfExists(file);
    }
  }

  @Test
  void twoHeadFiles() throws Exception {
    Path first = Files.createTempFile("vajram-two-head-first-", ".txt");
    Path second = Files.createTempFile("vajram-two-head-second-", ".txt");
    try {
      Files.writeString(first, "hello");
      Files.writeString(second, "cafe");
      assertThat(
              runVajram(
                  "twoHeadFiles",
                  "--separator",
                  "|",
                  "--filePath1",
                  first.toString(),
                  "--filePath2",
                  second.toString()))
          .isEqualTo("hello|cafe");
    } finally {
      Files.deleteIfExists(first);
      Files.deleteIfExists(second);
    }
  }

  // ponytail: hits the live api.weather.gov API, so these only assert on the stable response
  // shape (not exact content) and can flake on network/API outages. Upgrade: stub callHttp.
  @Test
  void activeWeatherAlerts() throws Exception {
    assertThat(run("target/debug/keka-samples", "activeWeatherAlerts"))
        .contains("\"type\": \"FeatureCollection\"");
  }

  @Test
  void activeWeatherAlertsCount() throws Exception {
    assertThat(run("target/debug/keka-samples", "activeWeatherAlertsCount"))
        .contains("\"total\"");
  }

  private static String runVajram(String vajram, String... arguments) throws Exception {
    String[] command = new String[arguments.length + 2];
    command[0] = "target/debug/keka-samples";
    command[1] = vajram;
    System.arraycopy(arguments, 0, command, 2, arguments.length);
    return run(command).trim().lines().reduce((ignored, last) -> last).orElse("");
  }

  private static String run(String... command) throws Exception {
    Process process =
        new ProcessBuilder(command)
            .directory(GENERATED_RUST.toFile())
            .redirectErrorStream(true)
            .start();
    String output = new String(process.getInputStream().readAllBytes());
    assertThat(process.waitFor()).withFailMessage(output).isEqualTo(0);
    return output;
  }
}
