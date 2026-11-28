package io.github.g1thappens.chat.architecture;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaCall.Predicates.target;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.assignableTo;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.properties.HasName.Predicates.name;
import static com.tngtech.archunit.core.domain.properties.HasName.Predicates.nameMatching;
import static com.tngtech.archunit.core.domain.properties.HasOwner.Predicates.With.owner;
import static com.tngtech.archunit.core.domain.properties.HasParameterTypes.Predicates.rawParameterTypes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.core.importer.Location;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.GeneralCodingRules;
import io.github.g1thappens.chat.ChatApplication;
import java.time.Clock;
import java.time.InstantSource;

/**
 * The layering and coding rules of the codebase.
 *
 * <p>Layer patterns are anchored at the base package, since {@code ..persistence..} alone would
 * also match {@code jakarta.persistence}, which the domain may use.
 */
@AnalyzeClasses(
    packagesOf = ChatApplication.class,
    importOptions = {
      ImportOption.DoNotIncludeTests.class,
      ArchitectureTest.ExcludeGeneratedCode.class
    })
class ArchitectureTest {

  /** Generated Protobuf code isn't ours to judge, but dependencies on it are still checked. */
  public static final class ExcludeGeneratedCode implements ImportOption {

    @Override
    public boolean includes(Location location) {
      return !location.contains("/api/proto/");
    }
  }

  private static final String API = "io.github.g1thappens.chat.api..";
  private static final String CONFIG = "io.github.g1thappens.chat.config..";
  private static final String DOMAIN = "io.github.g1thappens.chat.domain..";
  private static final String PERSISTENCE = "io.github.g1thappens.chat.persistence..";
  private static final String SERVICE = "io.github.g1thappens.chat.service..";

  @ArchTest
  static final ArchRule api_talks_only_to_service =
      noClasses()
          .that()
          .resideInAPackage(API)
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(PERSISTENCE, DOMAIN, CONFIG);

  @ArchTest
  static final ArchRule service_does_not_know_adapters =
      noClasses()
          .that()
          .resideInAPackage(SERVICE)
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(API, CONFIG);

  @ArchTest
  static final ArchRule domain_is_free_of_spring_and_upper_layers =
      noClasses()
          .that()
          .resideInAPackage(DOMAIN)
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("org.springframework..", PERSISTENCE, SERVICE, API, CONFIG);

  @ArchTest
  static final ArchRule persistence_knows_only_domain =
      noClasses()
          .that()
          .resideInAPackage(PERSISTENCE)
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(SERVICE, API, CONFIG);

  @ArchTest
  static final ArchRule no_package_cycles =
      slices().matching("io.github.g1thappens.chat.(**)").should().beFreeOfCycles();

  /** Every {@code now} of java.time reads the system clock unless it's given a clock. */
  @ArchTest
  static final ArchRule time_comes_from_the_injected_clock =
      noClasses()
          .should()
          .callMethodWhere(
              target(owner(resideInAPackage("java.time..")))
                  .and(target(name("now")))
                  .and(not(target(rawParameterTypes(Clock.class)))))
          .orShould()
          .callMethod(System.class, "currentTimeMillis");

  /**
   * The one clock comes from the configuration, a system clock anywhere else would bypass it. That
   * covers every factory for one: {@code Clock.system…}, {@code Clock.tickMillis} and its siblings,
   * and {@code InstantSource.system()}. {@code Clock.tick(Clock, Duration)} only wraps a given
   * clock.
   */
  @ArchTest
  static final ArchRule only_the_clock_configuration_creates_a_clock =
      noClasses()
          .that()
          .doNotHaveSimpleName("ClockConfig")
          .should()
          .callMethodWhere(
              target(owner(assignableTo(InstantSource.class)))
                  .and(target(nameMatching("system.*|tick(Millis|Seconds|Minutes)"))));

  @ArchTest
  static final ArchRule no_field_injection =
      GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION;

  @ArchTest
  static final ArchRule no_standard_streams =
      GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS;

  @ArchTest
  static final ArchRule no_generic_exceptions =
      GeneralCodingRules.NO_CLASSES_SHOULD_THROW_GENERIC_EXCEPTIONS;

  @ArchTest
  static final ArchRule no_java_util_logging =
      GeneralCodingRules.NO_CLASSES_SHOULD_USE_JAVA_UTIL_LOGGING;
}
