const assert = require("assert");
const fs = require("fs");
const os = require("os");
const path = require("path");
const { ensureStableJre, inspectJre } = require("../src/javaRuntime");

const tempRoot = fs.mkdtempSync(path.join(os.tmpdir(), "bodayan-jre-test-"));
const dataDir = path.join(tempRoot, "appdata");
const localJre = path.join(dataDir, "jre");
const bundleRoot = path.join(tempRoot, "bundle");
const bundledJre = path.join(bundleRoot, "jre");
const loggerLines = [];
const logger = {
  log: (...args) => loggerLines.push(args.join(" ")),
  warn: (...args) => loggerLines.push(args.join(" "))
};
const fakeSpawnSync = () => ({
  status: 0,
  stdout: "",
  stderr: 'openjdk version "17.0.21"',
  error: null
});

function makeJre(root, includeJvmConfig) {
  fs.mkdirSync(path.join(root, "bin", "server"), { recursive: true });
  fs.mkdirSync(path.join(root, "lib"), { recursive: true });
  fs.writeFileSync(path.join(root, "bin", "java.exe"), "mock java");
  fs.writeFileSync(path.join(root, "bin", "server", "jvm.dll"), "mock jvm");
  if (includeJvmConfig) fs.writeFileSync(path.join(root, "lib", "jvm.cfg"), "-server KNOWN\n");
}

try {
  makeJre(bundledJre, true);
  makeJre(localJre, false);
  fs.writeFileSync(path.join(dataDir, "launcher-data.txt"), "keep");

  const broken = inspectJre(localJre, { platform: "win32", spawnSync: fakeSpawnSync });
  assert.strictEqual(broken.ok, false);
  assert.match(broken.reason, /lib[\\/]jvm\.cfg/);

  const recoveredJava = ensureStableJre({
    localJre,
    dataDir,
    sourceRoots: [bundleRoot],
    logger,
    platform: "win32",
    spawnSync: fakeSpawnSync,
    pid: "fixture"
  });

  assert.strictEqual(recoveredJava, path.join(localJre, "bin", "java.exe"));
  assert.strictEqual(inspectJre(localJre, { platform: "win32", spawnSync: fakeSpawnSync }).ok, true);
  assert.strictEqual(fs.readFileSync(path.join(dataDir, "launcher-data.txt"), "utf8"), "keep");
  assert.strictEqual(fs.existsSync(path.join(localJre, "lib", "jvm.cfg")), true);
  assert.strictEqual(fs.existsSync(path.join(dataDir, ".jre-stage-fixture")), false);
  assert(loggerLines.some((line) => line.includes("закреплённая JRE повреждена")));
  assert(loggerLines.some((line) => line.includes("закреплена и проверена")));

  const realJreCandidates = [
    path.join(__dirname, "..", "dist", "win-unpacked", "resources", "jre"),
    path.join(__dirname, "..", "jre")
  ];
  const realJre = realJreCandidates.find((candidate) => inspectJre(candidate).ok);
  if (process.platform === "win32" && realJre) {
    const realDataDir = path.join(tempRoot, "real-appdata");
    const realLocalJre = path.join(realDataDir, "jre");
    makeJre(realLocalJre, false);
    const actualJava = ensureStableJre({
      localJre: realLocalJre,
      dataDir: realDataDir,
      sourceRoots: [path.dirname(realJre)],
      logger,
      platform: "win32",
      pid: "actual"
    });
    assert.strictEqual(actualJava, path.join(realLocalJre, "bin", "java.exe"));
    assert.strictEqual(inspectJre(realLocalJre).ok, true);
    console.log("  PASS recovers the report's missing-jvm.cfg case using a real Java 17 JRE");
  } else {
    console.log("  SKIP real JRE recovery probe (Windows runtime not present)");
  }

  console.log("javaRuntime tests");
  console.log("  PASS rejects a JRE missing jvm.cfg");
  console.log("  PASS validates the Windows JVM DLL under bin/server");
  console.log("  PASS restores an incomplete persistent JRE from the bundled runtime");
  console.log("  PASS preserves unrelated app data and removes staging files");
} finally {
  fs.rmSync(tempRoot, { recursive: true, force: true });
}
