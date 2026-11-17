import { existsSync, readFileSync, readdirSync, statSync, writeFileSync } from "node:fs";
import { createHash } from "node:crypto";
import { spawnSync } from "node:child_process";
import { inflateRawSync } from "node:zlib";
import { basename, dirname, extname, join, resolve } from "node:path";

// Billing G0V2-18 license audit (offline, deterministic, fail-closed).
// Scope: resolved Maven runtime dependencies (POM license chain + jar LICENSE/NOTICE
// entries), packaged app-image jars, bundled runtime metadata, and in-repo assets.
// It never downloads anything, never modifies dependencies, and never approves
// third-party terms on the owner's behalf: unknown or redistributable-ambiguous
// items are reported as REVIEW_REQUIRED.

const args = process.argv.slice(2);
function option(name, fallback = null) {
    const index = args.indexOf(name);
    return index >= 0 && index + 1 < args.length ? args[index + 1] : fallback;
}
const repo = resolve(option("--repo", process.cwd()));
const depsFile = resolve(option("--deps", join(repo, "build", "license-deps.txt")));
const m2 = resolve(option("--m2",
    join(process.env.USERPROFILE || process.env.HOME || ".", ".m2", "repository")));
const runtimeReleaseFile = resolve(option("--runtime-release",
    join(repo, "dist", "Billing", "runtime", "release")));
const runtimeJava = resolve(option("--runtime-java",
    join(repo, "dist", "Billing", "runtime", "bin", "java.exe")));
const zipFile = option("--zip", join(repo, "build", "r12-portable", "BillingRC-2.1.0-portable.zip"));
const provenanceFile = option("--asset-provenance",
    join(repo, "docs", "trade-fusion", "final-delivery", "ASSET_PROVENANCE.md"));
const jsonOut = option("--json-out", join(repo, "build", "license-audit.json"));
const strict = args.includes("--strict");

function fail(message, code = 1) {
    console.error("LICENSE_AUDIT_FAILED " + String(message).replace(/[\r\n]/g, " ").slice(0, 300));
    process.exit(code);
}

const ALLOWED = [
    { id: "Apache-2.0", match: /^(the\s+)?apache(\s+software)?\s+licen[cs]e(,)?(\s+version)?\s*2\.0$/i },
    { id: "Apache-2.0", match: /^apache-2\.0$/i },
    { id: "MIT", match: /^mit(\s+licen[cs]e)?$/i },
    { id: "BSD-3-Clause", match: /^bsd(\s+licen[cs]e|-3-clause|\s+3-clause)?$/i },
    { id: "BSD-2-Clause", match: /^bsd-2-clause$/i },
    { id: "EPL-2.0", match: /^(epl-2\.0|eclipse\s+public\s+licen[cs]e\s*-?\s*v?\s*2\.0)$/i },
    { id: "LGPL-2.1", match: /^lgpl-2\.1(-only|-or-later)?$/i },
    { id: "LGPL-2.1", match: /^lgpl\s+2\.1$/i },
    { id: "GPL-2.0-with-classpath-exception", match: /^gplv?2\+?ce$/i },
    { id: "GPL-2.0-with-classpath-exception", match: /^gpl-2\.0-with-classpath-exception$/i }
];
const DENIED = [
    { id: "AGPL", match: /\bagpl\b/i },
    { id: "SSPL", match: /\bsspl\b/i },
    { id: "GPL-3.0 (no classpath exception)", match: /^gpl-?3/i },
    { id: "Commons-Clause", match: /commons\s+clause/i },
    { id: "CC-BY-NC", match: /(cc[- ]by[- ]nc|non[- ]commercial)/i }
];

function classify(name) {
    const clean = String(name || "").replace(/\s+/g, " ").trim();
    for (const rule of DENIED) if (rule.match.test(clean)) return { status: "DENIED", id: rule.id };
    for (const rule of ALLOWED) if (rule.match.test(clean)) return { status: "ALLOWED", id: rule.id };
    return { status: "UNKNOWN", id: clean || "(empty)" };
}

function sha256(bytes) {
    return createHash("sha256").update(bytes).digest("hex");
}

/** Minimal ZIP reader (central directory + stored/deflate) with bounds checks. */
function readZipEntries(file) {
    const buffer = readFileSync(file);
    let eocd = -1;
    for (let i = buffer.length - 22; i >= Math.max(0, buffer.length - 65557); i--) {
        if (buffer.readUInt32LE(i) === 0x06054b50) { eocd = i; break; }
    }
    if (eocd < 0) throw new Error("ZIP end record not found");
    const total = buffer.readUInt16LE(eocd + 10);
    let offset = buffer.readUInt32LE(eocd + 16);
    const entries = [];
    for (let index = 0; index < total; index++) {
        if (offset + 46 > buffer.length || buffer.readUInt32LE(offset) !== 0x02014b50) {
            throw new Error("ZIP central directory is malformed");
        }
        const method = buffer.readUInt16LE(offset + 10);
        const compressedSize = buffer.readUInt32LE(offset + 20);
        const nameLength = buffer.readUInt16LE(offset + 28);
        const extraLength = buffer.readUInt16LE(offset + 30);
        const commentLength = buffer.readUInt16LE(offset + 32);
        const localOffset = buffer.readUInt32LE(offset + 42);
        const nameEnd = offset + 46 + nameLength;
        if (nameEnd > buffer.length || localOffset + 30 > buffer.length) {
            throw new Error("ZIP entry out of bounds");
        }
        const name = buffer.toString("utf8", offset + 46, nameEnd);
        const localNameLength = buffer.readUInt16LE(localOffset + 26);
        const localExtraLength = buffer.readUInt16LE(localOffset + 28);
        const dataStart = localOffset + 30 + localNameLength + localExtraLength;
        const dataEnd = dataStart + compressedSize;
        if (dataEnd > buffer.length) throw new Error("ZIP data out of bounds: " + name);
        const raw = buffer.subarray(dataStart, dataEnd);
        let data = null;
        try {
            data = method === 0 ? raw : (method === 8 ? inflateRawSync(raw) : null);
        } catch {
            data = null;
        }
        entries.push({ name, data });
        offset += 46 + nameLength + extraLength + commentLength;
    }
    return entries;
}

function pomPath(groupId, artifactId, version) {
    return join(m2, ...groupId.split("."), artifactId, version, artifactId + "-" + version + ".pom");
}
function pomText(groupId, artifactId, version) {
    const path = pomPath(groupId, artifactId, version);
    return existsSync(path) ? readFileSync(path, "utf8") : null;
}
function parentOf(text) {
    const block = /<parent>([\s\S]*?)<\/parent>/.exec(text);
    if (!block) return null;
    const tag = name => {
        const match = new RegExp("<" + name + ">([\\s\\S]*?)</" + name + ">").exec(block[1]);
        return match ? match[1].trim() : null;
    };
    const groupId = tag("groupId"), artifactId = tag("artifactId"), version = tag("version");
    return groupId && artifactId && version ? { groupId, artifactId, version } : null;
}
function licensesOf(text) {
    const out = [];
    for (const block of text.matchAll(/<license>([\s\S]*?)<\/license>/g)) {
        const name = /<name>([\s\S]*?)<\/name>/.exec(block[1]);
        const url = /<url>([\s\S]*?)<\/url>/.exec(block[1]);
        out.push({
            name: name ? name[1].trim() : "",
            url: url ? url[1].trim() : ""
        });
    }
    return out;
}
function resolveLicenses(groupId, artifactId, version) {
    let current = { groupId, artifactId, version };
    const chain = [];
    const seen = new Set();
    while (current && chain.length < 8) {
        const key = current.groupId + ":" + current.artifactId + ":" + current.version;
        if (seen.has(key)) break;
        seen.add(key);
        const text = pomText(current.groupId, current.artifactId, current.version);
        if (text === null) {
            chain.push({ artifact: key, licenses: [], note: "POM_MISSING" });
            break;
        }
        const licenses = licensesOf(text);
        chain.push({ artifact: key, licenses });
        if (licenses.length > 0) break;
        current = parentOf(text);
    }
    return chain;
}

function parseDependencies(file) {
    if (!existsSync(file)) fail("dependency list not found: " + file);
    const rows = [];
    const ansi = /\x1b\[[0-9;]*m/g;
    for (const raw of readFileSync(file, "utf8").split(/\r?\n/)) {
        const line = raw.replace(ansi, "");
        const match = /^\s+([^:]+):([^:]+):jar(?::([^:]+))?:([^:]+):(\w+)/.exec(line);
        if (!match) continue;
        rows.push({
            groupId: match[1], artifactId: match[2],
            classifier: match[3] || null, version: match[4], scope: match[5]
        });
    }
    if (rows.length === 0) fail("dependency list parsed zero artifacts");
    return rows;
}

function auditArtifact(dep) {
    const relative = join(m2, ...dep.groupId.split("."), dep.artifactId, dep.version);
    const jarName = dep.artifactId + "-" + dep.version + (dep.classifier ? "-" + dep.classifier : "") + ".jar";
    const jarPath = join(relative, jarName);
    const result = {
        coordinates: dep.groupId + ":" + dep.artifactId + ":" + dep.version +
            (dep.classifier ? ":" + dep.classifier : ""),
        scope: dep.scope,
        jar: jarName,
        jarSha256: null,
        licenseDeclarations: [],
        licenseChain: [],
        jarLicenseEntries: [],
        resolved: [],
        status: "OK"
    };
    if (!existsSync(jarPath)) {
        result.status = "ARTIFACT_MISSING";
        return result;
    }
    const jarBytes = readFileSync(jarPath);
    result.jarSha256 = sha256(jarBytes);
    if (dep.groupId === "com.billing" || dep.groupId.startsWith("com.billing.")) {
        // 第一方项目模块（正式应用与 V6 现代模块）：不是第三方依赖，许可由项目自身覆盖。
        result.resolved.push({ id: "PROJECT_INTERNAL", status: "OK",
            declared: "first-party Billing module" });
        result.note = "first-party project module";
        return result;
    }
    const chain = resolveLicenses(dep.groupId, dep.artifactId, dep.version);
    result.licenseChain = chain.map(step => ({
        artifact: step.artifact,
        licenses: step.licenses.map(license => license.name),
        note: step.note || ""
    }));
    for (const step of chain) result.licenseDeclarations.push(...step.licenses);
    let entries;
    try {
        entries = readZipEntries(jarPath);
    } catch (error) {
        result.status = "JAR_UNREADABLE";
        result.note = error.message;
        return result;
    }
    for (const entry of entries) {
        const name = entry.name;
        if (/(^|\/)(LICENSE|LICENCE|NOTICE|COPYING|COPYRIGHT)([._-][^/]*)?$/i.test(name)) {
            const text = entry.data && entry.data.length <= 256 * 1024
                ? entry.data.toString("utf8") : null;
            result.jarLicenseEntries.push({
                name,
                sha256: entry.data ? sha256(entry.data) : null,
                preview: text ? text.slice(0, 240) : null,
                text
            });
        }
        if (/^META-INF\/MANIFEST\.MF$/i.test(name) && entry.data) {
            const text = entry.data.toString("utf8");
            for (const key of ["Bundle-License", "License-Name", "Implementation-Vendor"]) {
                const match = new RegExp("^" + key + ":\\s*(.+)$", "im").exec(text);
                if (match) result.jarLicenseEntries.push({ name, field: key, value: match[1].trim() });
            }
        }
    }
    const seen = new Set();
    for (const declaration of result.licenseDeclarations) {
        const verdict = classify(declaration.name);
        if (verdict.status === "DENIED") result.status = "POLICY_BLOCK";
        else if (verdict.status === "UNKNOWN" && result.status !== "POLICY_BLOCK") result.status = "REVIEW_REQUIRED";
        if (!seen.has(verdict.id)) {
            seen.add(verdict.id);
            result.resolved.push({ id: verdict.id, status: verdict.status, declared: declaration.name });
        }
    }
    if (result.resolved.length === 0) {
        result.status = "REVIEW_REQUIRED";
        result.note = "no license declaration found in POM chain or jar entries";
    }
    return result;
}

function auditRuntime() {
    const result = { releaseFile: runtimeReleaseFile, version: null, modules: [], vendor: null,
        vendorSource: null, status: "REVIEW_REQUIRED", note: "" };
    if (existsSync(runtimeReleaseFile)) {
        const text = readFileSync(runtimeReleaseFile, "utf8");
        const version = /JAVA_VERSION="([^"]+)"/.exec(text);
        const modules = /MODULES="([^"]+)"/.exec(text);
        result.version = version ? version[1] : null;
        result.modules = modules ? modules[1].split(/\s+/).filter(Boolean) : [];
    }
    if (process.platform === "win32") {
        // jpackage app-images may omit java.exe; fall back to the JVM library
        // version resource, which carries the runtime vendor identity.
        const candidates = [runtimeJava, join(dirname(runtimeJava), "server", "jvm.dll")];
        for (const candidate of candidates) {
            if (!existsSync(candidate)) continue;
            const query = spawnSync("powershell", ["-NoProfile", "-Command",
                "(Get-Item '" + candidate.replaceAll("'", "''") + "').VersionInfo.CompanyName"],
                { encoding: "utf8", timeout: 60000, windowsHide: true });
            const vendor = String(query.stdout || "").trim();
            if (vendor) {
                result.vendor = vendor;
                result.vendorSource = basename(candidate) + " VersionInfo";
                break;
            }
        }
    }
    if (!result.vendor && existsSync(runtimeReleaseFile)) {
        const text = readFileSync(runtimeReleaseFile, "utf8");
        const implementor = /IMPLEMENTOR="([^"]+)"/.exec(text);
        if (implementor) { result.vendor = implementor[1]; result.vendorSource = "release IMPLEMENTOR"; }
    }
    if (!result.vendor) {
        result.status = "REVIEW_REQUIRED";
        result.note = "runtime vendor unresolved";
    } else if (/oracle/i.test(result.vendor)) {
        // Oracle JDK runtime redistribution is governed by Oracle terms, not
        // GPLv2+CE. This must be an explicit owner decision for a redistributed ZIP.
        result.status = "REVIEW_REQUIRED";
        result.note = "Oracle JDK runtime redistribution requires documented Oracle terms acceptance " +
            "or rebuild with a GPLv2+CE OpenJDK build";
    } else {
        result.status = "OK";
        result.note = "GPLv2+CE-style OpenJDK runtime vendor";
    }
    return result;
}

function auditZip(expectedJarNames) {
    const result = { path: zipFile, present: existsSync(zipFile), appLibJars: [], unexpected: [],
        missing: [], runtimeVersion: null, status: "OK" };
    if (!existsSync(zipFile)) {
        result.status = "REVIEW_REQUIRED";
        result.note = "candidate ZIP not found";
        return result;
    }
    let entries;
    try {
        entries = readZipEntries(zipFile);
    } catch (error) {
        result.status = "POLICY_BLOCK";
        result.note = "candidate ZIP unreadable: " + error.message;
        return result;
    }
    for (const entry of entries) {
        const normalized = entry.name.replaceAll("\\", "/");
        if (/\/app\/lib\/[^/]+\.jar$/i.test(normalized)) result.appLibJars.push(basename(normalized));
        const release = /\/runtime\/release$/.exec(normalized);
        if (release && entry.data) {
            const version = /JAVA_VERSION="([^"]+)"/.exec(entry.data.toString("utf8"));
            if (version) result.runtimeVersion = version[1];
        }
    }
    result.appLibJars.sort();
    const allowed = new Set(expectedJarNames);
    result.unexpected = result.appLibJars.filter(name => !allowed.has(name));
    const packaged = new Set(result.appLibJars);
    result.missing = [...allowed].filter(name => !packaged.has(name));
    if (result.unexpected.length > 0 || result.missing.length > 0) result.status = "REVIEW_REQUIRED";
    return result;
}

function walkFiles(directory) {
    const files = [];
    if (!existsSync(directory)) return files;
    for (const name of readdirSync(directory)) {
        const path = join(directory, name);
        const info = statSync(path);
        if (info.isDirectory()) files.push(...walkFiles(path));
        else files.push(path);
    }
    return files;
}

function auditAssets() {
    const roots = [join(repo, "src", "main", "resources")];
    const extensions = new Set([".png", ".jpg", ".jpeg", ".gif", ".svg", ".ico", ".ttf", ".otf", ".woff", ".woff2"]);
    const files = roots.flatMap(walkFiles).filter(path => extensions.has(extname(path).toLowerCase()));
    const result = { files: [], count: files.length, provenanceDocument: provenanceFile,
        provenanceStatus: "MISSING", status: "OK" };
    for (const path of files) {
        const bytes = readFileSync(path);
        result.files.push({ path: path.replaceAll("\\", "/").replace(repo.replaceAll("\\", "/") + "/", ""),
            sha256: sha256(bytes), bytes: bytes.length });
    }
    result.files.sort((left, right) => left.path.localeCompare(right.path));
    const hasFonts = files.some(path => [".ttf", ".otf", ".woff", ".woff2"].includes(extname(path).toLowerCase()));
    if (existsSync(provenanceFile)) {
        const match = /STATUS:\s*([A-Z_]+)/.exec(readFileSync(provenanceFile, "utf8"));
        result.provenanceStatus = match ? match[1] : "UNPARSED";
    }
    if (hasFonts) result.status = "REVIEW_REQUIRED";
    else if (result.count > 0 && !["CONFIRMED", "USER_CONFIRMED_AI_GENERATED"]
        .includes(result.provenanceStatus)) result.status = "REVIEW_REQUIRED";
    return result;
}

function buildNotices(summary) {
    const lines = [];
    lines.push("# Billing 第三方软件许可与声明（THIRD_PARTY_NOTICES）");
    lines.push("");
    lines.push("- 生成工具：`tools/security/LicenseAudit.mjs`（离线、确定性；基于本机 Maven 仓库与发行候选）");
    lines.push("- 内容确定性：不写入运行时间/主机信息，同一依赖快照生成逐字节相同文件（D4 可重现构建约束）");
    lines.push("- 覆盖范围：运行时 Maven 依赖（" + summary.counts.artifacts + " 项）、内嵌运行时、便携 ZIP 与仓库素材");
    lines.push("- 第一方代码：Billing 应用代码版权归项目所有者；本文件仅覆盖第三方组件。");
    lines.push("- 分发方式：随 ZIP 便携版一同提供；各组件的完整许可文本见附录（取自组件 JAR 内 LICENSE/COPYING/NOTICE，去重后）。");
    lines.push("");
    lines.push("## 1. 运行时依赖清单");
    lines.push("");
    lines.push("| 依赖坐标 | 解析许可 | 状态 |");
    lines.push("|---|---|---|");
    for (const artifact of summary.artifacts) {
        lines.push("| " + artifact.coordinates + " | " +
            artifact.resolved.map(item => item.id).join(" / ") + " | " + artifact.status + " |");
    }
    lines.push("");
    const urls = new Map();
    for (const artifact of summary.artifacts) {
        for (const declaration of artifact.licenseDeclarations) {
            if (!declaration.url) continue;
            for (const resolved of artifact.resolved) {
                if (!urls.has(resolved.id)) urls.set(resolved.id, new Set());
                urls.get(resolved.id).add(declaration.url);
            }
        }
    }
    lines.push("## 2. 许可文本获取地址");
    lines.push("");
    for (const [id, set] of [...urls.entries()].sort((left, right) => left[0].localeCompare(right[0]))) {
        lines.push("- **" + id + "**：" + [...set].join(" , "));
    }
    if (urls.size === 0) lines.push("- （组件未声明 URL；见附录文本）");
    lines.push("");
    lines.push("## 3. 内嵌 Java 运行时");
    lines.push("");
    lines.push("- 版本：" + (summary.runtime.version || "unknown"));
    lines.push("- 供应方：" + (summary.runtime.vendor || "unresolved") +
        "（来源：" + (summary.runtime.vendorSource || "unknown") + "）");
    lines.push("- 状态：" + summary.runtime.status + " — " + summary.runtime.note);
    lines.push("- 模块：" + summary.runtime.modules.join(" "));
    lines.push("");
    lines.push("## 4. 发行物组成");
    lines.push("");
    lines.push("- 候选 ZIP：" + summary.zip.path);
    lines.push("- app/lib JAR 数：" + summary.zip.appLibJars.length +
        "；非清单项：" + (summary.zip.unexpected.join(", ") || "无") +
        "；缺失项：" + (summary.zip.missing.join(", ") || "无"));
    lines.push("- ZIP 内运行时版本：" + (summary.zip.runtimeVersion || "unknown"));
    lines.push("");
    lines.push("## 5. 仓库素材");
    lines.push("");
    lines.push("- 图片/字体文件：" + summary.assets.count + "（字体文件：" +
        summary.assets.files.filter(file => /\.(ttf|otf|woff2?)$/i.test(file.path)).length + "）");
    lines.push("- 来源登记：`ASSET_PROVENANCE.md`，STATUS=" + summary.assets.provenanceStatus);
    lines.push("");
    lines.push("## 6. 附录：组件随附许可文本（按内容去重）");
    lines.push("");
    const unique = new Map();
    for (const artifact of summary.artifacts) {
        for (const entry of artifact.jarLicenseEntries) {
            if (!entry.text || !entry.sha256) continue;
            if (!/(^|\/)(LICENSE|LICENCE|COPYING)([._-][^/]*)?$/i.test(entry.name)) continue;
            if (entry.text.trim().length < 80) continue;
            const record = unique.get(entry.sha256) || { text: entry.text.trim(), sources: new Set() };
            record.sources.add(artifact.coordinates + "!" + entry.name);
            unique.set(entry.sha256, record);
        }
    }
    let total = 0;
    for (const [hash, record] of unique) {
        if (total > 512 * 1024) {
            lines.push("- （其余文本因篇幅从略，源文件 SHA-256：" + hash + "）");
            continue;
        }
        total += record.text.length;
        lines.push("### " + [...record.sources].slice(0, 3).join(" ; ") +
            (record.sources.size > 3 ? " 等 " + record.sources.size + " 项" : ""));
        lines.push("");
        lines.push("````text");
        lines.push(record.text);
        lines.push("````");
        lines.push("");
    }
    const noticeTexts = new Map();
    for (const artifact of summary.artifacts) {
        for (const entry of artifact.jarLicenseEntries) {
            if (!entry.text || !entry.sha256) continue;
            if (!/(^|\/)(NOTICE)([._-][^/]*)?$/i.test(entry.name)) continue;
            if (entry.text.trim().length < 20) continue;
            const record = noticeTexts.get(entry.sha256) || { text: entry.text.trim(), sources: new Set() };
            record.sources.add(artifact.coordinates + "!" + entry.name);
            noticeTexts.set(entry.sha256, record);
        }
    }
    if (noticeTexts.size > 0) {
        lines.push("## 7. 附录：NOTICE 内容");
        lines.push("");
        for (const record of noticeTexts.values()) {
            lines.push("### " + [...record.sources].slice(0, 3).join(" ; "));
            lines.push("");
            lines.push("````text");
            lines.push(record.text);
            lines.push("````");
            lines.push("");
        }
    }
    return lines.join("\n") + "\n";
}

try {
    const deps = parseDependencies(depsFile);
    const artifacts = deps.map(auditArtifact);
    const expectedJarNames = deps.map(dep => dep.artifactId + "-" + dep.version +
        (dep.classifier ? "-" + dep.classifier : "") + ".jar");
    const runtime = auditRuntime();
    const zip = auditZip(expectedJarNames);
    const assets = auditAssets();
    const summary = {
        schema: "billing-license-audit/v1",
        generatedFrom: { depsFile, m2, runtimeReleaseFile, zip: zipFile },
        counts: {
            artifacts: artifacts.length,
            ok: artifacts.filter(row => row.status === "OK").length,
            reviewRequired: artifacts.filter(row => row.status === "REVIEW_REQUIRED").length,
            policyBlock: artifacts.filter(row => row.status === "POLICY_BLOCK").length,
            other: artifacts.filter(row => !["OK", "REVIEW_REQUIRED", "POLICY_BLOCK"].includes(row.status)).length
        },
        artifacts,
        runtime,
        zip,
        assets
    };
    summary.result = (artifacts.some(row => row.status === "POLICY_BLOCK") || zip.status === "POLICY_BLOCK")
        ? "POLICY_BLOCK"
        : (summary.counts.reviewRequired > 0 || summary.counts.other > 0 ||
            runtime.status === "REVIEW_REQUIRED" || zip.status === "REVIEW_REQUIRED" ||
            assets.status === "REVIEW_REQUIRED")
            ? "REVIEW_REQUIRED"
            : "OK";
    writeFileSync(jsonOut, JSON.stringify(summary, null, 2) + "\n");
    const noticesOut = option("--write-notices", "");
    if (noticesOut) {
        writeFileSync(noticesOut, buildNotices(summary));
        console.log("LICENSE_NOTICES_WRITTEN " + noticesOut);
    }
    for (const row of artifacts) {
        console.log("LICENSE_ARTIFACT " + row.status + " " + row.coordinates +
            " ids=" + row.resolved.map(item => item.id).join("|"));
    }
    console.log("LICENSE_RUNTIME " + runtime.status + " vendor=" + (runtime.vendor || "?") +
        " version=" + (runtime.version || "?"));
    console.log("LICENSE_ZIP " + zip.status + " jars=" + zip.appLibJars.length +
        " unexpected=" + zip.unexpected.length + " missing=" + zip.missing.length);
    console.log("LICENSE_ASSETS " + assets.status + " files=" + assets.count +
        " provenance=" + assets.provenanceStatus);
    console.log("LICENSE_AUDIT_RESULT=" + summary.result +
        " ok=" + summary.counts.ok + " review=" + summary.counts.reviewRequired +
        " block=" + summary.counts.policyBlock);
    if (summary.result === "POLICY_BLOCK") fail("denied license detected", 2);
    if (strict && summary.result !== "OK") fail("strict mode: review items remain", 3);
} catch (error) {
    fail(error.message);
}
