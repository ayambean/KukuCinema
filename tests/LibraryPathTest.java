package cn.family.cinema;
public class LibraryPathTest {
 static void check(String expected,String root,String input){if(!expected.equals(LibraryPath.relative(root,input)))throw new AssertionError(input);}
 static void reject(String root,String input){try{LibraryPath.relative(root,input);throw new AssertionError(input);}catch(IllegalArgumentException expected){}}
 public static void main(String[] args){
  check("","D:\\Movies","d:\\movies");check("动画/第一季","D:\\Movies","D:\\Movies\\动画\\第一季");
  check("动画/第一季","D:\\Movies","动画\\第一季");check("动画","D:\\Movies","d:/MOVIES/动画");
  check("第一季","/Users/parent/Movies","/Users/parent/Movies/第一季");check("","/Users/parent/Movies","");
  reject("D:\\Movies","D:\\Movies2\\private");reject("D:\\Movies","E:\\secret");reject("D:\\Movies","D:\\Movies\\..\\private");
  reject("D:\\Movies","\\\\server\\share");reject("/Movies","/Movies2/private");reject("/Movies","../private");reject("/Movies","season//one");
  System.out.println("Computer folder paths: Windows drive, separators, case and shared-root boundaries passed");
 }
}
