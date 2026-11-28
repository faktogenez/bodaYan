const assert = require("assert");
const fs = require("fs");
const path = require("path");

const mainPath = path.join(__dirname, "..", "main.js");
const source = fs.readFileSync(mainPath, "utf8");
const localJreDeclaration = source.indexOf("const LOCAL_JRE =");
const diagnosticConfigureCall = source.indexOf("diagnostic.configure({");

assert(localJreDeclaration >= 0, "LOCAL_JRE declaration must exist");
assert(diagnosticConfigureCall >= 0, "diagnostic.configure call must exist");
assert(
  localJreDeclaration < diagnosticConfigureCall,
  "LOCAL_JRE must be initialized before diagnostic.configure calls resolveJavaPath"
);
assert(
  source.includes('["java.exe", "javaw.exe"]'),
  "the Java console launcher must be preferred for MCLC's -version check"
);
assert(
  source.includes("windowsHide: process.platform === \"win32\""),
  "the Minecraft process must not show a Windows console"
);
assert(source.includes('path.join(root, "lib", "jvm.cfg")'), "the JRE must contain jvm.cfg");
assert(source.includes('spawnSync(javaExe, ["-version"]'), "the JRE must pass a version probe");
assert(source.includes("fs.renameSync(staging, LOCAL_JRE)"), "the repaired JRE must be installed from staging");

console.log("main initialization tests");
console.log("  PASS LOCAL_JRE is initialized before diagnostic.configure");
console.log("  PASS java.exe is preferred for the MCLC version check");
console.log("  PASS the Minecraft Java console is hidden on Windows");
console.log("  PASS a partial JRE is validated and atomically replaced");
