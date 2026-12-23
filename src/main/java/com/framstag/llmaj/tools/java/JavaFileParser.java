package com.framstag.llmaj.tools.java;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.PackageDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.ConditionalExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.stmt.*;
import com.github.javaparser.resolution.TypeSolver;
import com.github.javaparser.resolution.UnsolvedSymbolException;
import com.github.javaparser.resolution.declarations.ResolvedMethodDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedReferenceTypeDeclaration;
import com.github.javaparser.resolution.declarations.ResolvedValueDeclaration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.*;

import static com.github.javaparser.ast.expr.BinaryExpr.Operator.AND;
import static com.github.javaparser.ast.expr.BinaryExpr.Operator.OR;

public class JavaFileParser {
    private static final Logger logger = LoggerFactory.getLogger(JavaFileParser.class);

    /**
     * Parses one source file into the module manager.
     *
     * @param projectRoot the root of the project, the base of the path the source file is recorded with
     * @return true when the file contributed a type to the module, false when it could not be parsed or
     * carries no type, so the caller can count the files a module did not analyse
     */
    public static boolean parseJavaFile(Path srcFile,
                                      Path projectRoot,
                                      List<SpecialSubdirectory> specialSubdirectories,
                                      ModuleManager moduleManager,
                                      TypeSolver typeSolver) {
        try {
            logger.info("# Parsing java file '{}'...", srcFile);

            CompilationUnit cu = StaticJavaParser.parse(srcFile.toFile());

            SubdirectoryCategory category = ParserHelper.getCategoryOfFile(specialSubdirectories,
                    srcFile,
                    SubdirectoryCategory.OBJ);

            Optional<PackageDeclaration> packageDecl = cu.getPackageDeclaration();

            if (packageDecl.isEmpty()) {
                logger.debug("Cannot parse package information from file '{}'", srcFile);
                return false;
            }

            String packageName = packageDecl.get().getNameAsString();

            PackageManager pck = moduleManager.getOrAddPackageByName(packageName);

            if (cu.getPrimaryType().isEmpty()) {
                // A package-info.java or a file without a class belongs here: it is not a defect of the
                // run, and the count of such files is reported for the module by the caller.
                logger.debug("Cannot extract primary type from file '{}'", srcFile);
                return false;
            }

            if (cu.getPrimaryType().get().getFullyQualifiedName().isEmpty()) {
                logger.debug("Cannot extract primary type name from file '{}'", srcFile);
                return false;
            }

            BuildUnitManager buildUnit = pck.getOrAddBuildUnitByName(cu.getPrimaryType().get().getFullyQualifiedName().get());

            logger.info("Package: {}",pck.getName());
            logger.info("BuildUnit: {}",buildUnit.getName());

            ParserHelper.modifyClassAttributesByCategory(buildUnit, category);

            buildUnit.addImports(getCompilationUnitImports(cu, typeSolver));

            for (ClassOrInterfaceDeclaration type : cu.findAll(ClassOrInterfaceDeclaration.class)) {
                if (type.getFullyQualifiedName().isEmpty()) {
                    logger.error("Cannot extract fully qualified name from type '{}'", type);
                    continue;
                }

                String qualifiedName = getClassFileName(type);
                ClassManager classManager = buildUnit.getOrAddClassByName(qualifiedName);
                classManager.setInterface(type.isInterface());
                // Every type of the file was declared in that file, the nested ones as well.
                classManager.setSourceFile(ParserHelper.projectPath(projectRoot, srcFile));

                logger.info("Type: {}",classManager.getQualifiedName());

                type.getComment().ifPresent(comment -> classManager.setDocumentation(comment.getContent()));

                if (type.getExtendedTypes().isNonEmpty()) {
                    classManager.setSuperClass(type.getExtendedTypes().get(0).resolve().asReferenceType().getQualifiedName());
                }
                for (var iface : type.getImplementedTypes()) {
                    try {
                        classManager.addInterface(iface.resolve().asReferenceType().getQualifiedName());
                    } catch (UnsolvedSymbolException e) {
                        // Interface type not resolvable, skip
                    }
                }

                for (AnnotationExpr annotation : type.getAnnotations()) {
                    String annotationName = annotation.getName().asString();
                    String qualifiedAnnotationName = null;

                    try {
                        qualifiedAnnotationName = annotation.resolve().getQualifiedName();
                    } catch (UnsolvedSymbolException e) {
                        // Is expected and ignored
                    }

                    classManager.addAnnotation(new Annotation(annotationName, qualifiedAnnotationName));
                }

                List<MethodDeclaration> methods = type.getMethods();

                for (MethodDeclaration methodDeclaration : methods) {
                    ResolvedMethodDeclaration resolvedMethod = methodDeclaration.resolve();

                    String methodName = resolvedMethod.getName();
                    String methodDescriptor;

                    try {
                        methodDescriptor = resolvedMethod.getName() + resolvedMethod.toDescriptor();
                    } catch (UnsolvedSymbolException e) {
                        logger.debug("Cannot resolve Method API with class '{}' as parameter type", e.getName());
                        methodDescriptor = null;
                    }

                    if (methodDeclaration.isAbstract()) {
                        logger.debug("Skipping abstract method: '{}' / '{}'", methodName, methodDescriptor);
                        continue;
                    }

                    if (methodDeclaration.getBody().isEmpty() ||
                            methodDeclaration.getBody().get().getStatements().isEmpty()) {
                        logger.debug("Skipping method without body: '{}' / '{}'", methodName, methodDescriptor);
                        continue;
                    }

                    logger.debug("Method: {} / {}",
                            methodName,
                            methodDescriptor);

                    Method method = classManager.getOrAddMethodHeuristic(methodName, methodDescriptor);

                    if (method == null) {
                        logger.warn("Method '{}' for class '{}' is overloaded, but we do not have a descriptor for differentiation, skipping...",
                                methodName,
                                qualifiedName);

                        continue;
                    }

                    // Set method visibility and modifiers
                    switch (methodDeclaration.getAccessSpecifier()) {
                        case PUBLIC -> method.setVisibility(MethodVisibility.PUBLIC);
                        case PROTECTED -> method.setVisibility(MethodVisibility.PROTECTED);
                        case PRIVATE -> method.setVisibility(MethodVisibility.PRIVATE);
                        default -> method.setVisibility(MethodVisibility.PACKAGE_PRIVATE);
                    }
                    method.setStatic(methodDeclaration.isStatic());
                    method.setFinal(methodDeclaration.isFinal());
                    method.setParameterCount(methodDeclaration.getParameters().size());
                    method.setLinesOfCode(methodDeclaration.getBody().get().getStatements().size());
                    method.setNestingDepth(computeMaxDepth(methodDeclaration.getBody().get()));

                    methodDeclaration.getComment().ifPresent(comment -> method.setDocumentation(comment.getContent()));

                    for (AnnotationExpr annotation : methodDeclaration.getAnnotations()) {
                        String annotationName = annotation.getName().asString();
                        String qualifiedAnnotationName = null;

                        try {
                            qualifiedAnnotationName = annotation.resolve().getQualifiedName();
                        } catch (UnsolvedSymbolException e) {
                            // Is expected and ignored
                        }

                        method.addAnnotation(new Annotation(annotationName, qualifiedAnnotationName));

                    }

                    // All elements that create multiple executions paths
                    List<CatchClause> catchClause = methodDeclaration.findAll(CatchClause.class);
                    List<ConditionalExpr> ternaryExpr = methodDeclaration.findAll(ConditionalExpr.class);
                    List<DoStmt> doStmts = methodDeclaration.findAll(DoStmt.class);
                    List<ForStmt> forStmts = methodDeclaration.findAll(ForStmt.class);
                    List<IfStmt> ifStmts = methodDeclaration.findAll(IfStmt.class);
                    List<SwitchEntry> switchEntrys = methodDeclaration.findAll(SwitchEntry.class).stream().
                            filter(s -> !s.isDefault())
                            .toList();
                    List<WhileStmt> whileStmts = methodDeclaration.findAll(WhileStmt.class);

                    List<BinaryExpr> andExprs = methodDeclaration.findAll(BinaryExpr.class).stream().
                            filter(f -> f.getOperator() == AND).toList();
                    List<BinaryExpr> orExprs = methodDeclaration.findAll(BinaryExpr.class).stream().
                            filter(f -> f.getOperator() == OR).toList();

                    Integer cyclomaticComplexity = catchClause.size() +
                            ternaryExpr.size() +
                            doStmts.size() +
                            forStmts.size() +
                            ifStmts.size() +
                            switchEntrys.size() +
                            whileStmts.size() +
                            andExprs.size() +
                            orExprs.size() +
                            1;

                    method.setCyclomaticComplexity(cyclomaticComplexity);
                }

                // Handle constructors separately - getMethods() in JavaParser excludes constructors
                for (var constructorDeclaration : type.getConstructors()) {
                    String constructorDescriptor;

                    try {
                        constructorDescriptor = constructorDeclaration.getName().asString() + constructorDeclaration.toDescriptor();
                    } catch (UnsolvedSymbolException e) {
                        logger.debug("Cannot resolve constructor descriptor for '{}'", constructorDeclaration.getName().asString());
                        constructorDescriptor = null;
                    }

                    Method method = classManager.getOrAddMethodHeuristic(
                            constructorDeclaration.getName().asString(),
                            constructorDescriptor);

                    if (method == null) {
                        logger.warn("Constructor '{}' for class '{}' could not be added, skipping...",
                                constructorDeclaration.getName().asString(),
                                qualifiedName);
                        continue;
                    }

                    // Set constructor visibility and modifiers
                    switch (constructorDeclaration.getAccessSpecifier()) {
                        case PUBLIC -> method.setVisibility(MethodVisibility.PUBLIC);
                        case PROTECTED -> method.setVisibility(MethodVisibility.PROTECTED);
                        case PRIVATE -> method.setVisibility(MethodVisibility.PRIVATE);
                        default -> method.setVisibility(MethodVisibility.PACKAGE_PRIVATE);
                    }
                    method.setParameterCount(constructorDeclaration.getParameters().size());
                    method.setLinesOfCode(constructorDeclaration.getBody().getStatements().size());
                    method.setNestingDepth(computeMaxDepth(constructorDeclaration.getBody()));
                }

                // Extract fields from class declarations
                for (var fieldDeclaration : type.getFields()) {
                    MethodVisibility vis;
                    switch (fieldDeclaration.getAccessSpecifier()) {
                        case PUBLIC -> vis = MethodVisibility.PUBLIC;
                        case PROTECTED -> vis = MethodVisibility.PROTECTED;
                        case PRIVATE -> vis = MethodVisibility.PRIVATE;
                        default -> vis = MethodVisibility.PACKAGE_PRIVATE;
                    }

                    boolean isStatic = fieldDeclaration.isStatic();
                    boolean isFinal = fieldDeclaration.isFinal();

                    for (var variable : fieldDeclaration.getVariables()) {
                        String fieldName = variable.getName().asString();
                        String fieldType;

                        try {
                            fieldType = variable.getType().resolve().asReferenceType().getQualifiedName();
                        } catch (Exception e) {
                            fieldType = variable.getType().asString();
                        }

                        classManager.addField(new Field(fieldName, fieldType, vis, isStatic, isFinal));
                    }
                }
            }
            return true;
        } catch (Exception e) {
            // The file is left out of the module report. One record per file would repeat the same
            // condition thousands of times in a scanned tree, so the caller reports the count per module
            // and the detail stays at DEBUG.
            logger.debug("Cannot parse the source file '{}'", srcFile, e);

            return false;
        }
    }

    private static String getPackageName(ClassOrInterfaceDeclaration decl) {
        return decl.findAncestor(CompilationUnit.class)
                .flatMap(CompilationUnit::getPackageDeclaration)
                .map(PackageDeclaration::getNameAsString)
                .orElse("");
    }

    private static String getClassFileName(ClassOrInterfaceDeclaration decl) {
        StringBuilder name = new StringBuilder(decl.getNameAsString());

        Optional<Node> parent = decl.getParentNode();
        while (parent.isPresent()) {
            Node p = parent.get();
            if (p instanceof ClassOrInterfaceDeclaration) {
                name.insert(0, ((ClassOrInterfaceDeclaration) p).getNameAsString() + "$");
            } else if (p instanceof CompilationUnit) {
                // Package anhängen (optional)
                Optional<PackageDeclaration> pkg = ((CompilationUnit) p).getPackageDeclaration();
                pkg.ifPresent(packageDeclaration -> name.insert(0, packageDeclaration.getNameAsString() + "."));
                break;
            }
            parent = p.getParentNode();
        }
        return name.toString();
    }

    private static List<String> getCompilationUnitImports(CompilationUnit cu,
                                                          TypeSolver typeSolver) {
        Set<String> imports = new HashSet<>();

        cu.getImports().forEach(importDecl -> {
            if (!importDecl.isAsterisk()) {
                try {
                    ResolvedReferenceTypeDeclaration solved = typeSolver.solveType(importDecl.getName().asString());
                    //ResolvedType type = JavaParserFacade.get(typeSolver).solve(importDecl.getMetaModel().getName());
                    imports.add(solved.getQualifiedName());
                } catch (UnsolvedSymbolException e) {
                    // Errors are expected and will be ignored
                }
            }
        });

        cu.findAll(NameExpr.class).forEach(nameExpr -> {
            try {
                // JavaParser 3.29 widened NameExpr.resolve() from ResolvedValueDeclaration to
                // ResolvedDeclaration, because a name in expression position can also name a
                // type. Only a value declaration has a type to add, so the others are skipped.
                var resolved = nameExpr.resolve();
                if (resolved instanceof ResolvedValueDeclaration valueDeclaration
                        && valueDeclaration.getType().isReferenceType()) {
                    imports.add(valueDeclaration.getType().asReferenceType().getQualifiedName());
                }
            } catch (UnsolvedSymbolException ignored) {
            }
        });

        return new ArrayList<>(imports);
    }

    private static int computeMaxDepth(com.github.javaparser.ast.Node node) {
        int maxChildDepth = 0;
        for (var child : node.getChildNodes()) {
            if (child instanceof IfStmt || child instanceof ForStmt
                    || child instanceof WhileStmt || child instanceof DoStmt
                    || child instanceof SwitchStmt || child instanceof TryStmt
                    || child instanceof ForEachStmt) {
                maxChildDepth = Math.max(maxChildDepth,
                        1 + computeMaxDepth(child));
            } else {
                maxChildDepth = Math.max(maxChildDepth,
                        computeMaxDepth(child));
            }
        }
        return maxChildDepth;
    }

}
