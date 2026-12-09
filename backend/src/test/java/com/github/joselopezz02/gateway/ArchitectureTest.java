package com.github.joselopezz02.gateway;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Checks the rules in .claude/rules/architecture.md on the compiled classes,
 * so a wrong import fails the build instead of waiting for a review.
 */
@AnalyzeClasses(packages = "com.github.joselopezz02.gateway", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

	// allowEmptyShould: there are no domain classes yet. Remove it once payment/domain
	// exists, so the rule can't pass silently if the package is ever renamed.
	@ArchTest
	static final ArchRule domainIsPlainJava = classes()
			.that().resideInAPackage("..domain..")
			.should().onlyDependOnClassesThat(
					resideInAnyPackage("java..", "..domain..").and(not(resideInAPackage("java.sql.."))))
			.because("domain/ is plain Java: no Spring, JDBC, Jackson or validation annotations")
			.allowEmptyShould(true);

	@ArchTest
	static final ArchRule constructorInjectionOnly = NO_CLASSES_SHOULD_USE_FIELD_INJECTION
			.allowEmptyShould(true);

}
