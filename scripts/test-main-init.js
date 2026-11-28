const assert = require("assert");
const fs = require("fs");
const path = require("path");

const mainPath = path.join(__dirname, "..", "main.js");
const source = fs.readFileSync(mainPath, "utf8");
const runtimeSource = fs.readFileSync(path.join(__dirname, "..", "src", "javaRuntime.js"), "utf8");
const localJreDeclaration = source.indexOf("const LOCAL_JRE =");
const diagnosticConfigureCall = source.indexOf("diagnostic.configure({");

assert(localJreDeclaration >= 0, "LOCAL_JRE declaration must exist");
assert(diagnosticConfigureCall >= 0, "diagnostic.configure call must exist");
assert(
  localJreDeclaration < diagnosticConfigureCall,
  "LOCAL_JRE must be initialized before diagnostic.configure calls resolveJavaPath"
);
assert(
  runtimeSource.includes('["java.exe", "javaw.exe"]'),
  "the Java console launcher must be preferred for MCLC's -version check"
);
assert(
  source.includes("windowsHide: process.platform === \"win32\""),
  "the Minecraft process must not show a Windows console"
);
assert(
  source.includes("javaRuntime.ensureStableJre("),
  "main must delegate JRE recovery to the tested runtime helper"
);
assert(
  source.includes("javaRuntime.inspectJre("),
  "fallback Java candidates must pass JRE validation"
);

console.log("main initialization tests");
console.log("  PASS LOCAL_JRE is initialized before diagnostic.configure");
console.log("  PASS java.exe is preferred for the MCLC version check");
console.log("  PASS the Minecraft Java console is hidden on Windows");
console.log("  PASS main uses the validated Java runtime helper");
