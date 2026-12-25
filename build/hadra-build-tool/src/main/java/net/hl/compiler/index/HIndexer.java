package net.hl.compiler.index;

import net.thevpc.jeep.JIndexer;
import net.thevpc.jeep.core.JIndexQuery;
import net.hl.compiler.ast.HNDeclareType;

import java.util.Set;

public interface HIndexer extends JIndexer {

    void indexProject(HIndexedProject project);

    /**
     * @return the repository of the platform classes, read from their class files with their full
     * generic signatures (the index keeps erased types only), or null when there is none
     */
    default net.thevpc.jeep.repo.JTypeRepository sdkRepository() {
        return null;
    }

    /** @return true when the source id (as stored on an indexed class) is a platform class source */
    default boolean isSdkSource(String source) {
        return false;
    }

    Set<HIndexedClass> searchTypes();

    HIndexedClass searchType(String fullName);

    Set<HIndexedClass> searchTypes(JIndexQuery query);

    Set<HIndexedPackage> searchPackages();

    Set<HIndexedPackage> searchPackages(JIndexQuery query);

    /**
     * first package with fullName
     *
     * @param fullName fullName
     * @return
     */
    HIndexedPackage searchPackage(String fullName);

    Set<HIndexedField> searchFields(String declaringType, String fieldNameOrNull, boolean inherited);

    Set<HIndexedField> searchFields(JIndexQuery query, boolean inherited);

    Set<HIndexedMethod> searchMethods(String declaringType, String methodNameOrNull, boolean inherited);

    Set<HIndexedMethod> searchMethods(JIndexQuery query, boolean inherited);

    Set<HIndexedConstructor> searchConstructors(String declaringType);

    Set<HIndexedConstructor> searchConstructors(JIndexQuery query);

    HIndexedProject searchProject(String projectRoot);

    Set<HIndexedProject> searchProjects();

    void indexType(HIndexedClass p);

    void indexField(HIndexedField p);

    void indexMethod(HIndexedMethod p);

    void indexConstructor(HIndexedConstructor p);

    void indexDeclareType(String uuid, HNDeclareType item);
}
