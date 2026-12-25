package com.flipkart.krystal.lattice.ext.quarkus.codegen;

import static jakarta.interceptor.Interceptor.Priority.PLATFORM_BEFORE;
import static javax.lang.model.element.Modifier.PUBLIC;

import com.flipkart.krystal.codegen.common.models.CodeGenUtility;
import com.flipkart.krystal.codegen.common.models.CodegenPhase;
import com.flipkart.krystal.codegen.common.spi.CodeGenerator;
import com.flipkart.krystal.lattice.codegen.LatticeCodegenContext;
import com.flipkart.krystal.lattice.codegen.spi.LatticeCodeGeneratorProvider;
import com.google.auto.service.AutoService;
import com.palantir.javapoet.AnnotationSpec;
import com.palantir.javapoet.ClassName;
import com.palantir.javapoet.JavaFile;
import com.palantir.javapoet.MethodSpec;
import com.palantir.javapoet.ParameterSpec;
import com.palantir.javapoet.TypeName;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.runtime.annotations.CommandLineArguments;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import java.lang.reflect.Type;
import javax.lang.model.element.TypeElement;

/**
 * Generates the class which starts the lattice application before Quarkus opens its port.
 *
 * <p>Quarkus opens its port after all observers of {@link StartupEvent} have returned, and calls
 * {@link io.quarkus.runtime.QuarkusApplication#run} only after that. So starting the lattice
 * application in the run method would let requests in before the Krystal graph exists. The
 * generated observer has the earliest priority so that the application's own observers can use the
 * graph.
 */
@AutoService(LatticeCodeGeneratorProvider.class)
public class QuarkusStartupGenProvider implements LatticeCodeGeneratorProvider {

  @Override
  public CodeGenerator create(LatticeCodegenContext latticeCodegenContext) {
    return () -> {
      CodeGenUtility util = latticeCodegenContext.codeGenUtility().codegenUtil();
      if (!CodegenPhase.FINAL.equals(latticeCodegenContext.codegenPhase())) {
        util.note(
            "Skipping Quarkus startup generation because this is not codegen phase: "
                + CodegenPhase.FINAL);
        return;
      }
      TypeElement latticeApp = latticeCodegenContext.latticeAppTypeElement();
      ClassName className =
          ClassName.get(
              util.processingEnv()
                  .getElementUtils()
                  .getPackageOf(latticeApp)
                  .getQualifiedName()
                  .toString(),
              latticeApp.getSimpleName() + "_QuarkusStartup");
      MethodSpec startMethod =
          MethodSpec.methodBuilder("start")
              .addParameter(
                  ParameterSpec.builder(StartupEvent.class, "event")
                      .addAnnotation(Observes.class)
                      .addAnnotation(
                          AnnotationSpec.builder(Priority.class)
                              .addMember("value", "$L", PLATFORM_BEFORE)
                              .build())
                      .build())
              .addParameter(TypeName.get(latticeApp.asType()), "latticeApp")
              .addParameter(
                  ParameterSpec.builder((Type) String[].class, "args")
                      .addAnnotation(CommandLineArguments.class)
                      .build())
              .addException(Exception.class)
              .addStatement("latticeApp.start(args)")
              .build();
      util.generateSourceFile(
          className.canonicalName(),
          JavaFile.builder(
                  className.packageName(),
                  util.classBuilder(
                          className.simpleName(), latticeApp.getQualifiedName().toString())
                      .addModifiers(PUBLIC)
                      .addAnnotation(ApplicationScoped.class)
                      .addMethod(startMethod)
                      .build())
              .build(),
          latticeApp);
    };
  }
}
