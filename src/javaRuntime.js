const fs = require("fs");
const path = require("path");
const { spawnSync } = require("child_process");

function javaExeIn(dir, platform = process.platform, fileSystem = fs) {
  const names = platform === "win32" ? ["java.exe", "javaw.exe"] : ["java"];
  for (const name of names) {
    const executable = path.join(dir, name);
    if (fileSystem.existsSync(executable)) return executable;
  }
  return "";
}

function inspectJre(root, options = {}) {
  const fileSystem = options.fs || fs;
  const probeProcess = options.spawnSync || spawnSync;
  const platform = options.platform || process.platform;
  const javaExe = javaExeIn(path.join(root, "bin"), platform, fileSystem);
  if (!javaExe) return { ok: false, reason: "bin/java executable is missing" };

  if (platform === "win32") {
    const required = [
      path.join(root, "lib", "jvm.cfg"),
      path.join(root, "bin", "server", "jvm.dll")
    ];
    const missing = required.find((file) => !fileSystem.existsSync(file));
    if (missing) return { ok: false, javaExe, reason: `required runtime file is missing: ${missing}` };
  }

  let probe;
  try {
    probe = probeProcess(javaExe, ["-version"], {
      encoding: "utf8",
      timeout: 15000,
      windowsHide: true
    });
  } catch (err) {
    return { ok: false, javaExe, reason: err.message };
  }

  const output = `${probe.stdout || ""}\n${probe.stderr || ""}`;
  if (probe.error || probe.status !== 0 || !/version\s+"17\./i.test(output)) {
    return {
      ok: false,
      javaExe,
      reason: probe.error ? probe.error.message : (output.trim() || `java exited with code ${probe.status}`)
    };
  }
  return { ok: true, javaExe };
}

function ensureStableJre({ localJre, dataDir, sourceRoots, logger, fs: fileSystem = fs, spawnSync: probeProcess = spawnSync, platform = process.platform, pid = process.pid }) {
  const inspect = (root) => inspectJre(root, { fs: fileSystem, spawnSync: probeProcess, platform });
  const existing = inspect(localJre);
  if (existing.ok) return existing.javaExe;
  if (existing.javaExe || fileSystem.existsSync(localJre)) {
    logger.warn("[java] закреплённая JRE повреждена, будет восстановлена:", existing.reason);
  }

  let staging = "";
  let backup = "";
  try {
    const candidates = (sourceRoots || [])
      .filter(Boolean)
      .map((root) => path.join(root, "jre"));
    const rejected = [];
    let source = "";
    for (const candidate of candidates) {
      const result = inspect(candidate);
      if (result.ok) {
        source = candidate;
        break;
      }
      if (fileSystem.existsSync(candidate)) rejected.push(`${candidate}: ${result.reason}`);
    }
    if (!source) {
      logger.warn(
        "[java] исправная встроенная JRE не найдена:",
        rejected.join(" | ") || "runtime candidates are missing"
      );
      return "";
    }
    if (path.resolve(source) === path.resolve(localJre)) return "";

    fileSystem.mkdirSync(dataDir, { recursive: true });
    staging = path.join(dataDir, `.jre-stage-${pid}`);
    backup = path.join(dataDir, `.jre-backup-${pid}-${Date.now()}`);
    fileSystem.rmSync(staging, { recursive: true, force: true });
    fileSystem.cpSync(source, staging, { recursive: true });

    const staged = inspect(staging);
    if (!staged.ok) {
      throw new Error("копия встроенной JRE не прошла проверку: " + staged.reason);
    }

    if (fileSystem.existsSync(localJre)) fileSystem.renameSync(localJre, backup);
    fileSystem.renameSync(staging, localJre);
    const installed = inspect(localJre);
    if (!installed.ok) throw new Error("закреплённая JRE не прошла проверку: " + installed.reason);
    if (fileSystem.existsSync(backup)) {
      try {
        fileSystem.rmSync(backup, { recursive: true, force: true });
      } catch (err) {
        logger.warn("[java] не удалось удалить резервную копию JRE:", err.message);
      }
    }
    logger.log("[java] встроенная JRE закреплена и проверена:", localJre);
    return installed.javaExe;
  } catch (err) {
    try {
      if (fileSystem.existsSync(localJre) && backup && fileSystem.existsSync(backup)) {
        fileSystem.rmSync(localJre, { recursive: true, force: true });
      }
      if (backup && fileSystem.existsSync(backup) && !fileSystem.existsSync(localJre)) {
        fileSystem.renameSync(backup, localJre);
      }
    } catch (restoreError) {
      logger.warn("[java] не удалось восстановить прежнюю JRE после ошибки:", restoreError.message);
    }
    logger.warn("[java] не удалось закрепить встроенную JRE:", err.message);
    return "";
  } finally {
    try {
      if (staging && fileSystem.existsSync(staging)) {
        fileSystem.rmSync(staging, { recursive: true, force: true });
      }
    } catch (cleanupError) {
      logger.warn("[java] не удалось удалить временную копию JRE:", cleanupError.message);
    }
  }
}

module.exports = { javaExeIn, inspectJre, ensureStableJre };
