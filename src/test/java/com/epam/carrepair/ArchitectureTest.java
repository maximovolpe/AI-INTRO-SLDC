package com.epam.carrepair;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Enforces the allowed-dependency table of the Architecture Notes in {@code context/PLAN.md}.
 * Rules allow empty matches because packages appear incrementally.
 */
class ArchitectureTest {

	private static final String ROOT = "com.epam.carrepair";

	private static final Map<String, Set<String>> ALLOWED_DEPENDENCIES = Map.of(
			"domain", Set.of(),
			"problem", Set.of(),
			"entity", Set.of("domain"),
			"repository", Set.of("entity", "domain"),
			"service", Set.of("repository", "entity", "domain", "problem"),
			"security", Set.of("service", "repository", "entity", "domain", "problem"),
			"web", Set.of("service", "security", "domain", "problem"),
			"config", Set.of("domain", "problem", "entity", "repository", "service", "security", "web"));

	private static JavaClasses productionClasses;

	@BeforeAll
	static void importProductionClasses() {
		productionClasses = new ClassFileImporter()
				.withImportOption(new ImportOption.DoNotIncludeTests())
				.importPackages(ROOT);
	}

	@TestFactory
	Stream<DynamicTest> eachPackageDependsOnlyOnItsAllowedPackages() {
		return ALLOWED_DEPENDENCIES.entrySet().stream()
				.map(layer -> DynamicTest.dynamicTest(layer.getKey() + " depends only on " + layer.getValue(),
						() -> assertOnlyAllowedDependencies(layer.getKey(), layer.getValue())));
	}

	@Test
	void nothingDependsOnConfig() {
		noClasses()
				.that().resideOutsideOfPackage(packageOf("config"))
				.should().dependOnClassesThat().resideInAPackage(packageOf("config"))
				.allowEmptyShould(true)
				.check(productionClasses);
	}

	@Test
	void domainStaysFreeOfSpringAndPersistenceApis() {
		noClasses()
				.that().resideInAPackage(packageOf("domain"))
				.should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta.persistence..",
						"org.hibernate..")
				.allowEmptyShould(true)
				.check(productionClasses);
	}

	@Test
	void controllersAndWebTypesNeverReachEntitiesOrRepositories() {
		noClasses()
				.that().resideInAPackage(packageOf("web"))
				.should().dependOnClassesThat().resideInAnyPackage(packageOf("entity"), packageOf("repository"))
				.allowEmptyShould(true)
				.check(productionClasses);
	}

	@Test
	void topLevelPackagesHaveNoCycles() {
		slices().matching(ROOT + ".(*)..")
				.should().beFreeOfCycles()
				.allowEmptyShould(true)
				.check(productionClasses);
	}

	@Test
	void everyLayerOfTheTableIsCoveredByARule() {
		assertThat(ALLOWED_DEPENDENCIES.keySet())
				.containsExactlyInAnyOrder("domain", "problem", "entity", "repository", "service", "security", "web",
						"config");
		ALLOWED_DEPENDENCIES.values()
				.forEach(allowed -> assertThat(ALLOWED_DEPENDENCIES.keySet()).containsAll(allowed));
	}

	private static void assertOnlyAllowedDependencies(String layer, Set<String> allowed) {
		List<String> forbidden = ALLOWED_DEPENDENCIES.keySet().stream()
				.filter(other -> !other.equals(layer) && !allowed.contains(other))
				.map(ArchitectureTest::packageOf)
				.toList();
		if (forbidden.isEmpty()) {
			return;
		}
		noClasses()
				.that().resideInAPackage(packageOf(layer))
				.should().dependOnClassesThat().resideInAnyPackage(forbidden.toArray(String[]::new))
				.allowEmptyShould(true)
				.check(productionClasses);
	}

	private static String packageOf(String layer) {
		return ROOT + "." + layer + "..";
	}

}
