package com.pointplatform.user;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * 서비스 안의 레이어 의존 방향 (ModuleBoundaryTest 대체 — 도메인 간 경계는 이제 서비스·DB 권한이 강제한다, ADR-0024).
 * api → application → domain / infra, domain 은 아무것도 모른다.
 */
@AnalyzeClasses(packages = "com.pointplatform.user", importOptions = ImportOption.DoNotIncludeTests.class)
class LayerRuleTest {

    @ArchTest
    static final ArchRule domain_은_다른_레이어를_모른다 = noClasses()
            .that().resideInAPackage("..user.domain..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "..user.api..", "..user.application..", "..user.infra..", "..user.common..", "..user.ops..");

    @ArchTest
    static final ArchRule application_은_api_를_모른다 = noClasses()
            .that().resideInAPackage("..user.application..")
            .should().dependOnClassesThat().resideInAPackage("..user.api..");

    @ArchTest
    static final ArchRule infra_는_api_application_을_모른다 = noClasses()
            .that().resideInAPackage("..user.infra..")
            .should().dependOnClassesThat().resideInAnyPackage("..user.api..", "..user.application..");
}
