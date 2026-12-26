package net.thevpc.hl.test;

import net.thevpc.hl.test.util.RunHelper;
import net.thevpc.hl.test.util.TestHelper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** programs are compiled, run, and their output compared: the acceptance level for "it works" */
public class TestEndToEnd {
    @BeforeAll
    static void beforeAll() {
        TestHelper.openWorkspace();
    }

    private static void expectSources(String expectedStdout, String... sources) {
        RunHelper.Result r = RunHelper.runSources(sources);
        Assertions.assertTrue(r.ok(), r.toString());
        Assertions.assertEquals(expectedStdout, r.stdout, r.toString());
    }

    private static void expect(String source, String expectedStdout) {
        RunHelper.Result r = RunHelper.run(source);
        Assertions.assertTrue(r.ok(), r.toString());
        Assertions.assertEquals(expectedStdout, r.stdout, r.toString());
    }

    @Test
    public void hello() {
        expect("println(\"hello world\");", "hello world\n");
    }

    @Test
    public void arithmetic() {
        expect("int x=4;\nprintln(x+1);\nprintln(x*3-2);", "5\n10\n");
    }

    @Test
    public void functionsAndRecursion() {
        expect("fun int fact(int n){ if(n<=1) return 1; return n*fact(n-1); }\nprintln(fact(5));\nprintln(fact(10));", "120\n3628800\n");
    }

    @Test
    public void expressionBodiedFunction() {
        expect("fun int sq(int x)-> x*x;\nprintln(sq(7));", "49\n");
    }

    @Test
    public void whileAndFor() {
        expect("int s=0;\nfor(int i=1;i<=10;i++){ s+=i; }\nprintln(s);\nint b=3;\nwhile(b>0){ println(b--); }", "55\n3\n2\n1\n");
    }

    @Test
    public void stringConcatAndInterpolation() {
        expect("String a=\"x\";\nString b=a+\"y\";\nprintln(b);\nint n=3;\nprintln($\"n=$n, n+1=${n+1}\");", "xy\nn=3, n+1=4\n");
    }

    @Test
    public void listsAndMaps() {
        expect("import java.util.*;\nList<String> l=ArrayList();\nl.add(\"a\");\nl.add(\"b\");\nprintln(l.size());\nprintln(l[1]);\nMap<String,Integer> m=HashMap();\nm.put(\"k\",5);\nprintln(m.get(\"k\"));", "2\nb\n5\n");
    }

    @Test
    public void arrays() {
        expect("int[] a=[1,2,3];\nprintln(a.length);\nprintln(a[2]);\na[0]=9;\nprintln(a[0]);", "3\n3\n9\n");
    }

    @Test
    public void ifElse() {
        expect("int x=5;\nif(x>3){ println(\"big\"); } else { println(\"small\"); }", "big\n");
    }

    @Test
    public void classes() {
        expect("class Counter{ int n; fun void inc(){ n++; } fun int get()-> n; }\nCounter c=Counter();\nc.inc();\nc.inc();\nprintln(c.get());", "2\n");
    }

    @Test
    public void tuples() {
        expect("var u=(1,2.0);\nprintln(u._1);\nprintln(u._2);", "1\n2.0\n");
    }

    @Test
    public void lambdas() {
        expect("import java.util.function.*;\nFunction<Integer,Integer> f=(x)->x+1;\nprintln(f.apply(4));", "5\n");
    }

    @Test
    public void tryCatch() {
        expect("try{ int z=Integer.parseInt(\"x\"); println(z); }catch(NumberFormatException e){ println(\"bad\"); }", "bad\n");
    }

    @Test
    public void lambdaPassedToLibraryMethod() {
        expect("import java.util.*;\nList<Integer> l=ArrayList();\nl.add(1);\nl.add(2);\nl.forEach(x->println(x*10));", "10\n20\n");
    }

    @Test
    public void lambdaPassedToUserFunction() {
        expect("import java.util.function.*;\nfun int twice(IntUnaryOperator f, int v)-> f.applyAsInt(f.applyAsInt(v));\nprintln(twice(x->x+3, 1));", "7\n");
    }

    @Test
    public void forEachOverList() {
        expect("import java.util.*;\nList<String> l=ArrayList();\nl.add(\"a\");\nl.add(\"b\");\nfor(s : l){ println(s); }", "a\nb\n");
    }

    @Test
    public void staticFieldsAndMethodsOfJdk() {
        expect("println(Math.max(3,9));\nprintln(Integer.MAX_VALUE);\nprintln(Integer.parseInt(\"42\")+1);", "9\n2147483647\n43\n");
    }

    @Test
    public void stringMethods() {
        expect("String s=\"Hello\";\nprintln(s.length());\nprintln(s.toUpperCase());\nprintln(s.substring(1,3));\nprintln(s.charAt(0));", "5\nHELLO\nel\nH\n");
    }

    @Test
    public void stringBuilder() {
        expect("StringBuilder sb=StringBuilder();\nsb.append(\"a\");\nsb.append(1);\nprintln(sb.toString());", "a1\n");
    }

    @Test
    public void classWithConstructor() {
        expect("class Animal{ String name; init(String n){ name=n; } fun String speak()-> name+\" speaks\"; }\nAnimal a=Animal(\"Rex\");\nprintln(a.speak());", "Rex speaks\n");
    }

    @Test
    public void classWithPrimaryConstructor() {
        expect("class Point(int x,int y){ fun int sum()-> x+y; }\nPoint p=Point(3,4);\nprintln(p.sum());", "7\n");
    }

    @Test
    public void staticMethodsAndFields() {
        expect("class Util{ static fun int twice(int v)-> v*2; static int K=5; }\nprintln(Util.twice(21));\nprintln(Util.K);", "42\n5\n");
    }

    @Test
    public void switchStatement() {
        expect("int x=2;\nswitch(x){ case 1: println(\"one\"); case 2: println(\"two\"); default: println(\"many\"); }", "two\n");
    }

    @Test
    public void exceptionsAreThrownAndCaught() {
        expect("fun int div(int a,int b){ if(b==0) throw IllegalArgumentException(\"zero\"); return a/b; }\n"
                + "try{ println(div(6,3)); println(div(1,0)); }catch(IllegalArgumentException e){ println(e.getMessage()); }", "2\nzero\n");
    }

    @Test
    public void doubleArithmeticAndCasts() {
        expect("double d=7/2;\nprintln(d);\ndouble e=7/2.0;\nprintln(e);\nint i=(int)3.9;\nprintln(i);", "3.0\n3.5\n3\n");
    }

    @Test
    public void mainFunction() {
        expect("fun void main(String[] args){ println(\"in main\"); }", "in main\n");
    }

    @Test
    public void nestedLoopsAndBreak() {
        expect("int c=0;\nfor(int i=0;i<5;i++){ for(int j=0;j<5;j++){ if(j>i) break; c++; } }\nprintln(c);", "15\n");
    }

    @Test
    public void primaryConstructorWithDefaultValue() {
        expect("class Box(int w,int h=1){ fun int area()-> w*h; }\nprintln(Box(3,4).area());\nprintln(Box(5).area());", "12\n5\n");
    }

    @Test
    public void interfaceAndImplementation() {
        expect("@interface class Shape{ fun double area(); }\n"
                + "class Sq : Shape{ double s; init(double s){ this.s=s; } fun double area()-> s*s; }\n"
                + "Shape x=Sq(3.0);\nprintln(x.area());", "9.0\n");
    }

    @Test
    public void interfaceKeyword() {
        expect("interface Greeter{ fun String greet(String n); }\n"
                + "class Polite : Greeter{ fun String greet(String n)-> \"Dear \"+n; }\n"
                + "Greeter g=Polite();\nprintln(g.greet(\"Ana\"));", "Dear Ana\n");
    }

    @Test
    public void twoFilesSamePackage() {
        expectSources("hi Ana\n",
                "class Greeter{ fun String greet(String n)-> \"hi \"+n; }",
                "Greeter g=Greeter();\nprintln(g.greet(\"Ana\"));");
    }

    @Test
    public void twoFilesWithPackages() {
        expectSources("42\n",
                "package org.acme.util;\nclass Maths{ static fun int answer()-> 42; }",
                "import org.acme.util.Maths;\nprintln(Maths.answer());");
    }

    @Test
    public void ownGenericClass() {
        expect("class Box<T>{ T v; init(T v){ this.v=v; } fun T get()-> v; }\nBox<String> b=Box(\"x\");\nprintln(b.get());\nBox<Integer> c(7);\nprintln(c.get()+1);", "x\n8\n");
    }

    @Test
    public void ownGenericFunction() {
        expect("import java.util.*;\nfun <T> T first(List<T> l)-> l.get(0);\nList<String> l=ArrayList();\nl.add(\"q\");\nprintln(first(l));", "q\n");
    }

    @Test
    public void genericClassWithBoundAndTwoParameters() {
        expect("class Pair<A,B extends Number>{ A a; B b; init(A a,B b){ this.a=a; this.b=b; } fun A first()-> a; fun double second()-> b.doubleValue(); }\n"
                + "Pair<String,Integer> p=Pair(\"k\",5);\nprintln(p.first());\nprintln(p.second());", "k\n5.0\n");
    }

    @Test
    public void templateWithStaticTypeAndValue() {
        expect("class Window<T, \\G, int N>{ T last; fun int capacity()-> N; fun String kind()-> \"G\"; fun String named()-> \"G\"; }\n"
                + "Window<String, Long, 5> w();\nprintln(w.capacity());", "5\n");
    }

    @Test
    public void templateInstancesAreDistinctClasses() {
        expect("class Cell<\\G>{ G v; fun String tag()-> \"cell\"; }\n"
                + "Cell<Integer> a();\nCell<String> b();\na.v=7;\nb.v=\"x\";\nprintln(a.v);\nprintln(b.v);\nprintln(a.getClass()==b.getClass());", "7\nx\nfalse\n");
    }

    @Test
    public void templateNameSplicing() {
        expect("class Finder<\\G>{ fun String find\\{G}()-> \"found\"; }\n"
                + "Finder<Customer> f();\nprintln(f.findCustomer());", "found\n");
    }

    @Test
    public void genericMethodReturnTypeIsInferred() {
        expect("import java.util.*;\nfun <T> T first(List<T> l)-> l.get(0);\nList<String> l=ArrayList();\nl.add(\"hello\");\nString s=first(l);\nprintln(s.length());\nprintln(first(l).length());", "5\n5\n");
    }

    @Test
    public void genericMethodWithBound() {
        expect("fun <T extends Comparable<T>> T biggest(T a,T b){ if(a.compareTo(b)>=0) return a; return b; }\nprintln(biggest(3,9));\nprintln(biggest(\"a\",\"b\"));", "9\nb\n");
    }

    @Test
    public void genericMethodInsideGenericClass() {
        expect("class Box<T>{ T v; init(T v){ this.v=v; } fun <R> R apply(java.util.function.Function<T,R> f)-> f.apply(v); }\nBox<Integer> b(20);\nprintln(b.apply(x->x+1));", "21\n");
    }

    @Test
    public void ifExpressionAsFunctionBodyAndValue() {
        expect("fun int sign(int x)-> if(x>0) 1 else if(x<0) -1 else 0;\nprintln(sign(5));\nprintln(sign(-3));\nprintln(sign(0));\nint y=if(sign(2)>0) 10 else 20;\nprintln(y);", "1\n-1\n0\n10\n");
    }

    @Test
    public void ifStatementStillWorks() {
        expect("int x=3;\nif(x>2){ println(\"big\"); } else if(x>1){ println(\"mid\"); } else { println(\"small\"); }", "big\n");
    }

    @Test
    public void ifWithoutParenthesesAsValue() {
        expect("int a=3;\nint x=if a>0 10 else 20;\nprintln(x);\nint y=if a>5 1 else if a>2 2 else 3;\nprintln(y);", "10\n2\n");
    }

    @Test
    public void ifBodyStartingWithAnOperatorToken() {
        expect("int a=3;\nboolean b=true;\nprintln(if a>0 -1 else 2);\nprintln(if b (7) else 8);\nprintln(if a>0 a+1 else a-1);\nprintln(if a>0 a*2 else 0);", "-1\n7\n4\n6\n");
    }

    @Test
    public void ifWithoutParenthesesAsStatement() {
        expect("int a=3;\nif a>2 { println(\"big\"); } else { println(\"small\"); }\nif a>5 { println(\"huge\"); } else if a>1 { println(\"mid\"); } else { println(\"low\"); }", "big\nmid\n");
    }

    private static final String HOOKS = "import java.util.function.*;\nclass Maybe(boolean has){ }\nclass Count(int n){ }\nfun <R> R ifElse(Maybe m, Supplier<R> t, Supplier<R> e){ if(m.has) return t.get(); return e.get(); }\nfun void ifElse(Maybe m, Runnable t, Runnable e){ if(m.has) t.run(); else e.run(); }\nfun <R> R ifElse(Count c, Supplier<R> t, Supplier<R> e){ if(c.n>0) return t.get(); return e.get(); }\n";

    @Test
    public void userDefinedIfForAType() {
        expect(HOOKS + "Maybe yes(true);\nMaybe no(false);\nprintln(if yes \"present\" else \"absent\");\nprintln(if no \"present\" else \"absent\");", "present\nabsent\n");
    }

    @Test
    public void userDefinedIfIsChosenByTheConditionType() {
        expect(HOOKS + "Maybe m(false);\nCount c(3);\nprintln(if m 1 else 2);\nprintln(if c 10 else 20);\nCount z(0);\nprintln(if z 10 else 20);", "2\n10\n20\n");
    }

    @Test
    public void elseIfChainMixesBooleanAndCustomConditions() {
        expect(HOOKS + "Maybe m(true);\nint a=1;\nprintln(if a>5 \"big\" else if m \"maybe\" else \"none\");\nprintln(if m \"first\" else if a>0 \"second\" else \"third\");", "maybe\nfirst\n");
    }

    @Test
    public void userDefinedIfAsStatement() {
        expect(HOOKS + "Maybe m(true);\nif m { println(\"yes\"); } else { println(\"no\"); }\nMaybe n(false);\nif n { println(\"yes\"); } else { println(\"no\"); }", "yes\nno\n");
    }

    @Test
    public void branchesOfAUserDefinedIfAreLazy() {
        expect(HOOKS + "fun int boom(){ println(\"evaluated\"); return 1; }\nMaybe m(false);\nprintln(if m boom() else 2);", "2\n");
    }

    private static final String INLINE_HOOK = "import java.util.function.*;\nclass Maybe(boolean has){ }\n"
            + "@inline fun void ifElse(Maybe m, Runnable t, Runnable e){ if(m.has) t.run(); else e.run(); }\n";

    @Test
    public void inlineConstructKeepsBreakAndMutableCaptures() {
        expect(INLINE_HOOK + "Maybe yes(true);\nint count=0;\nfor(int i=0;i<5;i++){ if yes { count++; if(i==2) break; } else { count=100; } }\nprintln(count);", "3\n");
    }

    @Test
    public void inlineConstructKeepsContinue() {
        expect(INLINE_HOOK + "Maybe no(false);\nint s=0;\nfor(int i=0;i<5;i++){ if no { s+=100; } else { if(i%2==0) continue; s+=i; } }\nprintln(s);", "4\n");
    }

    @Test
    public void inlineConstructKeepsReturnOfTheEnclosingFunction() {
        expect(INLINE_HOOK + "fun int f(Maybe m){ if m { return 1; } else { return 2; } }\nMaybe yes(true);\nMaybe no(false);\nprintln(f(yes));\nprintln(f(no));", "1\n2\n");
    }

    @Test
    public void inlineConstructInAnElseIfChain() {
        expect(INLINE_HOOK + "Maybe no(false);\nMaybe yes(true);\nint a=1;\nint r=0;\nif no { r=1; } else if a>5 { r=2; } else if yes { r=3; } else { r=4; }\nprintln(r);", "3\n");
    }

    @Test
    public void continueSkipsToTheNextIteration() {
        expect("int s=0;\nfor(int i=0;i<6;i++){ if(i%2==0) continue; s+=i; }\nprintln(s);\nint k=0;\nwhile(k<5){ k++; if(k==3) continue; println(k); }", "9\n1\n2\n4\n5\n");
    }

    private static final String RETRY = "@construct fun void retry(int times, Runnable body, Runnable else_){ for(int k=0;k<times;k++){ body.run(); } else_.run(); }\n";

    @Test
    public void userConstructWithAClause() {
        expect(RETRY + "int n=0;\nretry 3 { n+=2; } else { n+=100; }\nprintln(n);", "106\n");
    }

    @Test
    public void userConstructClauseIsOptionalAndHeadMayBeParenthesised() {
        expect(RETRY + "int n=0;\nretry (2) { n++; }\nprintln(n);", "2\n");
    }

    @Test
    public void userConstructBodyCanReturnFromTheEnclosingFunction() {
        expect(RETRY + "fun int firstBig(int[] xs){ int seen=0; retry 1 { for(x : xs){ seen++; if(x>10) return seen; } } return -1; }\nprintln(firstBig([1,2,30,4]));\nprintln(firstBig([1,2]));", "3\n-1\n");
    }

    @Test
    public void userConstructBodyCanBreakAndContinueTheEnclosingLoop() {
        expect(RETRY + "int s=0;\nfor(int i=0;i<10;i++){ retry 1 { if(i%2==0) continue; if(i>6) break; s+=i; } }\nprintln(s);", "9\n");
    }

    @Test
    public void userConstructWithTwoHeadsAndTwoClauses() {
        expect("@construct fun void between(int lo, int hi, Runnable body, Runnable below_, Runnable above_){ int v=lo+hi; if(v<10) below_.run(); else if(v>20) above_.run(); else body.run(); }\n"
                + "between (3, 4) { println(\"mid\"); } below { println(\"low\"); } above { println(\"high\"); }\n"
                + "between (8, 5) { println(\"mid\"); } below { println(\"low\"); } above { println(\"high\"); }\n"
                + "between (30, 1) { println(\"mid\"); } below { println(\"low\"); } above { println(\"high\"); }", "low\nmid\nhigh\n");
    }

    @Test
    public void constructNameCanBeAliased() {
        expect("@construct(\"unless\") fun void unlessImpl(boolean c, Runnable body){ if(!c) body.run(); }\nunless (1>2) { println(\"ran\"); }\nunless (2>1) { println(\"skipped\"); }", "ran\n");
    }

    private static final String FIRST_OR = "@construct fun int firstOr(int fallback, Supplier<Integer> candidate){ int v=candidate.get(); if(v>0) return v; return fallback; }\n";

    @Test
    public void userConstructWithAValueInitialisesAVariable() {
        expect("import java.util.function.*;\n" + FIRST_OR + "int calls=0;\nint a = firstOr 7 { calls++ };\nint b = firstOr 7 { calls + 4 };\nprintln(a);\nprintln(b);\nprintln(calls);", "7\n5\n1\n");
    }

    @Test
    public void userConstructWithAValueCanBeAssigned() {
        expect("import java.util.function.*;\n" + FIRST_OR + "int r=0;\nr = firstOr 9 { 3 };\nprintln(r);", "3\n");
    }

    @Test
    public void forExpressionMapsToAList() {
        expect("import java.util.*;\nList<Integer> xs = [1,2,3];\nvar ys = for(x : xs) -> x*2;\nprintln(ys.size());\nprintln(ys.get(2));", "3\n6\n");
    }

    @Test
    public void forExpressionYieldsFlatAcrossNestedLoops() {
        expect("import java.util.*;\nList<Integer> xs = [1,2,3];\nList<Integer> ws = [10,20];\nvar zs = for(x : xs) -> { for(w : ws) { yield x*w; } };\nprintln(zs.size());\nprintln(zs.get(5));\nList<String> ss = for(x : xs) -> { yield \"a\" + x; yield \"b\" + x; };\nprintln(ss.get(3));", "6\n60\nb2\n");
    }

    private static final String SUM = "import java.util.function.*;\n"
            + "@quantifier fun int sum(Iterable<Integer> d, Function<Integer,Integer> f){ int s=0; for(x : d){ s=s+f.apply(x); } return s; }\n"
            + "@quantifier fun int sum(Iterable<Integer> d, Predicate<Integer> c, Function<Integer,Integer> f){ int s=0; for(x : d){ if(c.test(x)) s=s+f.apply(x); } return s; }\n";

    @Test
    public void quantifierSumsOverARange() {
        expect(SUM + "int n = 5;\nprintln(sum(i : 1..n) -> i*i);", "55\n");
    }

    @Test
    public void quantifierHasAConditionAndNestedBinders() {
        expect(SUM + "println(sum(i : 1..4 if i % 2 == 0) -> i);\nprintln(sum(i : 1..4, j : 1..4) -> i*j);", "6\n100\n");
    }

    @Test
    public void quantifierCanBeAliasedAndReturnABoolean() {
        expect("import java.util.function.*;\n@quantifier(\"forall\") fun boolean allOf(Iterable<Integer> d, Predicate<Integer> p){ for(x : d){ if(!p.test(x)) return false; } return true; }\nprintln(forall(i : 1..5) -> i > 0);\nprintln(forall(i : 1..5) -> i > 1);", "true\nfalse\n");
    }

    @Test
    public void compoundAssignmentUnboxesTheRightSide() {
        expect("import java.util.*;\nList<Integer> xs=[1,2,3];\nint s=0;\nfor(x : xs){ s+=x; }\nInteger b=10;\ns*=b;\nprintln(s);", "60\n");
    }

    private static final String BUDGET = "import java.util.function.*;\nclass Budget(int left){ fun boolean spend(){ if(left<=0) return false; left=left-1; return true; } }\n";

    @Test
    public void whileIsRedefinableByConditionType() {
        expect(BUDGET + "fun void whileDo(Supplier<Budget> c, Runnable body){ Budget b=c.get(); while(b.spend()){ body.run(); } }\nint n=0;\nBudget b = Budget(3);\nwhile b { n=n+1; }\nprintln(n);", "3\n");
    }

    @Test
    public void inlineWhileKeepsBreakContinueAndDoesNotCaptureNames() {
        expect(BUDGET + "@inline fun void whileDo(Supplier<Budget> c, Runnable body){ Budget b=c.get(); while(b.spend()){ body.run(); } }\n"
                + "fun int run(){ int n=0; int k=0; Budget b = Budget(10); while b { k=k+1; if(k==2) continue; if(k==5) break; n=n+1; } return n*10+k; }\nprintln(run());", "35\n");
    }

    @Test
    public void forIsRedefinableByDomainType() {
        expect("import java.util.function.*;\nclass Countdown(int from){ }\nfun void forEach(Countdown c, Consumer<Integer> body){ for(int i=c.from;i>0;i--){ body.accept(i); } }\nint s=0;\nCountdown cd = Countdown(4);\nfor(x : cd) { s = s + x; }\nprintln(s);", "10\n");
    }

    @Test
    public void inlineForKeepsBreakAndContinue() {
        expect("import java.util.function.*;\nclass Countdown(int from){ }\n@inline fun void forEach(Countdown c, Consumer<Integer> body){ for(int i=c.from;i>0;i--){ body.accept(i); } }\n"
                + "fun int run(){ int s=0; int i=100; Countdown cd = Countdown(6); for(x : cd) { if(x==5) continue; if(x==2) break; s = s + x; } return s*1000+i; }\nprintln(run());", "13100\n");
    }

    @Test
    public void tupleDestructuringAndGlobalListsWork() {
        expect("fun Tuple<int,int> m() -> (1,2);\nfun Tuple<int,int> n() -> (3,4);\nfun Tuple<int,Tuple<int,int>> p() -> (1,(2,3));\nint d,e;\n(d,e)=m();\nvar (f,g)=n();\nvar (v1,(v2,v3))=p();\nprintln(d+e+f+g+v1+v2+v3);", "16\n");
    }

    @Test
    public void severalDestructuringsInOneMethodAndClassCallsTopLevelFunction() {
        expect("fun Tuple<int,int> n() -> (3,4);\nfun int f(){ var (a,b)=n(); var (c,d)=n(); return a+b+c+d; }\nclass K { fun int g(){ return f()+1; } }\nprintln(f());\nprintln(K().g());", "14\n15\n");
    }

    @Test
    public void tryCatchIsAnExpression() {
        expect("String s = \"12\";\nint a = try Integer.parseInt(s) catch 0;\nint b = try Integer.parseInt(\"zz\") catch -1;\nint c = try Integer.parseInt(\"zz\") catch(NumberFormatException e) 7 catch(RuntimeException) 8;\nprintln(a);\nprintln(b);\nprintln(c);", "12\n-1\n7\n");
    }

    @Test
    public void rangesAsArraysAndArraySelectors() {
        expect("int[10] arr((i)->2*i);\nint[] a1=3..9;\nint[] arr2=arr[3..9];\nprintln(a1.length);\nprintln(arr2[0]);\narr2[3..5]=arr[1..5];\nprintln(arr2[3]);\nprintln(arr2[5]);\nprintln(arr2[6]);\narr2[(i)->i%2==0]=arr[1..4];\nprintln(arr2[0]);\nprintln(arr2[2]);", "7\n6\n2\n6\n18\n2\n4\n");
    }

    @Test
    public void varTypeIsInferredThroughALaterFunction() {
        expect("var h=m(3);\nfun m(int x)-> x+1;\nvar g=f(h);\nfun f(int x)-> x*2;\nprintln(h);\nprintln(g);", "4\n8\n");
    }

    @Test
    public void elseAfterReturnAndOwnMethodCallsAndReturnedForExpression() {
        expect("class S { fun double total() -> 2.5;\n fun double a() -> total()+1;\n fun java.util.List<Integer> twice(java.util.List<Integer> xs) -> for(x : xs) -> x*2; }\n"
                + "fun String g(double t){ if t > 1000 return \"big\"; else if(t > 100) return \"medium\"; else return \"small\"; }\n"
                + "println(S().a());\nprintln(g(500));\nprintln(g(5));\njava.util.List<Integer> xs=[1,2,3];\nprintln(S().twice(xs).get(2));", "3.5\nmedium\nsmall\n6\n");
    }

    @Test
    public void genericPrimaryConstructorAndSuperCall() {
        expect("class Box<T>(T value, String error) { fun T get() -> value; }\nBox<String> b = Box(\"x\", null);\nprintln(b.get());\n"
                + "abstract class Base { String name; init(String name) { this.name = name; } }\nclass Derived : Base { init() { super(\"d\"); println(name); } }\nDerived();", "x\nd\n");
    }

    @Test
    public void enumsWithConstantsMembersAndSwitch() {
        expect("enum Level(String label, int weight) {\n    LOW(\"low\", 1), HIGH(\"high\", 9);\n    fun String show() -> label + \":\" + weight;\n}\n"
                + "println(Level.HIGH.show());\nprintln(Level.valueOf(\"LOW\").label);\nprintln(Level.values().length);\nprintln(Level.HIGH.ordinal());\n"
                + "fun int w(Level x) { switch(x) { case LOW: return 10; default: return 20; } }\n"
                + "println(w(Level.LOW) + w(Level.HIGH));\n"
                + "Level l = Level.HIGH;\nswitch(l) { case LOW: println(\"is low\"); break; case HIGH: println(\"is high\"); break; }",
                "high:9\nlow\n2\n1\n30\nis high\n");
    }

    @Test
    public void interfaceMethodWithABodyIsADefaultMethod() {
        expect("interface Taxed { fun double rate(); fun double tax(double a) -> a * rate(); }\nclass E : Taxed { fun double rate() -> 0.5; }\nprintln(E().tax(10));", "5.0\n");
    }

    @Test
    public void userExceptionExtendingAJdkClassCanBeThrownAndCaught() {
        expect("class UE : RuntimeException { init(String m) { super(m); } }\nfun void f() { throw UE(\"x\"); }\ntry { f(); } catch(UE e) { println(e.getMessage()); } finally { println(\"done\"); }", "x\ndone\n");
    }

    @Test
    public void genericVarargsAndNestedClassesInTypes() {
        expect("import java.util.*;\nprintln(Arrays.asList(\"a\",\"bb\").get(1).length());\nMap<String,Integer> m = TreeMap();\nm.put(\"k\", 3);\nfor(e : m.entrySet()) { println(e.getKey() + e.getValue()); }", "2\nk3\n");
    }

    @Test
    public void expressionBodyOfAForEachLoopIsAStatement() {
        expect("import java.util.*;\nList<String> l = ArrayList();\nl.add(\"a\");\nl.add(\"bb\");\nint n=0;\nfor(e : l) n++;\nprintln(n);", "2\n");
    }

    @Test
    public void wildcardTypesInProjectSignaturesAndLocals() {
        expect("import java.util.*;\nfun int f(Iterable<? extends CharSequence> x){ int n=0; for(e : x) n++; return n; }\nfun int g(List<?> x){ return x.size(); }\nfun void fill(List<? super Integer> x){ x.add(7); }\n"
                + "List<String> l = ArrayList();\nl.add(\"a\");\nl.add(\"bb\");\nList<Number> nums = ArrayList();\nfill(nums);\nList<? extends CharSequence> any = l;\n"
                + "println(f(l));\nprintln(g(l));\nprintln(nums.get(0));\nprintln(any.size());", "2\n2\n7\n2\n");
    }

    @Test
    public void switchIsRedefinableByTheSubjectType() {
        expect("class Shape(String kind, double size) { }\nfun boolean caseOf(Shape s, String kind) -> s.kind == kind;\nfun boolean caseOf(Shape s, double min) -> s.size >= min;\n"
                + "fun String describe(Shape s) { switch(s) { case \"circle\": return \"round\"; case \"square\"|\"cube\": return \"boxy\"; case 100.0: return \"huge\"; default: return \"unknown\"; } }\n"
                + "println(describe(Shape(\"circle\", 1)));\nprintln(describe(Shape(\"cube\", 2)));\nprintln(describe(Shape(\"tri\", 500)));\nprintln(describe(Shape(\"tri\", 3)));",
                "round\nboxy\nhuge\nunknown\n");
    }

    @Test
    public void tryResourceIsRedefinableAndAutoCloseableStillWorks() {
        expect("import java.util.function.*;\nclass Handle(String name) { }\nfun void using(Handle h, Consumer<Handle> body) { println(\"open \" + h.name); body.accept(h); println(\"close \" + h.name); }\n"
                + "try (h = Handle(\"x\")) { println(h.name); }\n"
                + "class Door(String name) : AutoCloseable { fun void close() { println(\"closed \" + name); } }\n"
                + "try (d = Door(\"d1\")) { println(\"inside \" + d.name); } finally { println(\"fin\"); }",
                "open x\nx\nclose x\ninside d1\nclosed d1\nfin\n");
    }

    @Test
    public void inlineTryResourceKeepsReturn() {
        expect("import java.util.function.*;\nclass Handle(String name) { }\n@inline fun void using(Handle h, Consumer<Handle> body) { println(\"open\"); body.accept(h); println(\"close\"); }\n"
                + "fun int f() { try (h = Handle(\"x\")) { if(h.name == \"x\") return 7; } return 1; }\nprintln(f());", "open\n7\n");
    }

    @Test
    public void streamsCollectAndFunctionalComposition() {
        expect("import java.util.*;\nimport java.util.function.*;\nimport java.util.stream.*;\nList<String> l = ArrayList();\nl.add(\"a\");\nList<String> r = l.stream().map(x -> x + \"!\").collect(Collectors.toList());\nprintln(r.get(0));\n"
                + "Function<Integer,Integer> twice = x -> x * 2;\nFunction<Integer,Integer> both = twice.andThen(x -> x + 1);\nprintln(both.apply(5));", "a!\n11\n");
    }

    @Test
    public void blockLambdaWithReturnIsACallableAndTopLevelMayThrowChecked() {
        expect("import java.util.*;\nimport java.util.concurrent.*;\nExecutorService pool = Executors.newFixedThreadPool(2);\nFuture<Integer> f = pool.submit(() -> { return 21 * 2; });\nprintln(f.get());\npool.shutdown();", "42\n");
    }

    @Test
    public void lambdaOfANestedGenericCallTakesItsParameterFromTheOuterCall() {
        expect("import java.util.*;\nimport java.util.stream.*;\nclass Job(String name, int cost) { }\nList<Job> jobs = ArrayList();\njobs.add(Job(\"b\", 70));\njobs.add(Job(\"a\", 30));\njobs.add(Job(\"c\", 10));\n"
                + "println(jobs.stream().max(Comparator.comparingInt(j -> j.cost)).get().name);\n"
                + "println(jobs.stream().sorted(Comparator.comparing(j -> j.name)).collect(Collectors.toList()).get(0).name);\n"
                + "Collections.sort(jobs, Comparator.comparing(j -> j.name));\nprintln(jobs.get(2).name);", "b\na\nc\n");
    }

    @Test
    public void genericClassReferringToItselfAndToAnotherGenericClass() {
        expect("class Node<T>(T value, Node<T> next) { }\nclass Holder<T> { Node<T> head = null; fun void set(Node<T> n){ head = n; } fun T get() -> head.value; }\n"
                + "Holder<String> h = Holder();\nh.set(Node(\"z\", null));\nprintln(h.get());", "z\n");
    }

    @Test
    public void projectClassBeatsAnOnDemandImportOfTheSameName() {
        expect("import java.util.*;\nclass Stack<T> { List<T> items = ArrayList(); fun void push(T v) { items.add(v); } fun int size() -> items.size(); fun boolean isEmpty() -> items.isEmpty(); }\n"
                + "Stack<String> s = Stack();\ns.push(\"a\");\nprintln(s.size());\nprintln(s.isEmpty());", "1\nfalse\n");
    }

    @Test
    public void dialectV1HeadsConstructorsAndVarDeclarations() {
        expect("@dialect prelude;\nimport java.util.*;\ntype interface Priced { fun Int price(); }\n"
                + "type class Product(String name, Int cents) : Priced {\n    var Int stock = 5;\n    fun this(String name) -> this(name, 100);\n    fun Int price() -> cents;\n    fun Bool inStock(Int qty) -> stock >= qty;\n}\n"
                + "var Product p(\"pen\");\nvar Int total = p.price() * 3, extra = 2;\nvar List<Int> xs = ArrayList();\nxs.add(7);\n"
                + "println(p.name + \" \" + total + \" \" + extra + \" \" + p.inStock(2) + \" \" + xs.get(0));", "pen 300 2 true 7\n");
    }

    @Test
    public void dialectV1OperatorDeclarations() {
        expect("@dialect prelude;\n@value type class Money(Long cents) {\n    def op Money (this + Money) { return Money(cents + value.cents); }\n    def op Money (this * Int) -> Money(cents * value);\n"
                + "    def op Bool (this < Money other) -> cents < other.cents;\n    def op Money (-this) -> Money(-cents);\n    fun String toString() -> \"\" + cents;\n}\n"
                + "var Money a = Money(500);\nvar Money b = Money(250);\nprintln(a + b);\nprintln(a * 2);\nprintln(b < a);\nprintln(-a);", "750\n1000\ntrue\n-500\n");
    }

    @Test
    public void dialectV1TypeAliasIsTheTargetType() {
        expect("@dialect prelude;\nimport java.util.*;\n@export type alias Names = List<String>;\ntype alias Count = Int;\n"
                + "fun Count size(Names xs) -> xs.size();\nvar Names ns = ArrayList();\nns.add(\"a\");\nns.add(\"b\");\nprintln(size(ns));", "2\n");
    }

    @Test
    public void dialectV1ValueClassComparesFields() {
        expect("@dialect prelude;\n@value type class P(Int x, String n) { }\n@value type class Q(Int y);\n"
                + "var P a = P(1, \"a\");\nvar P b = P(1, \"a\");\nprintln(a.equals(b));\nprintln(a.hashCode() == b.hashCode());\nprintln(a.equals(P(2, \"a\")));\nprintln(Q(3).equals(Q(3)));", "true\ntrue\nfalse\ntrue\n");
    }
}
