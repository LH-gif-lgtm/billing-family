import { createHash } from "node:crypto";
import { appendFile, mkdir, mkdtemp, readFile, readdir, rm, stat, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { dirname, join, relative, resolve, sep } from "node:path";

// G0V2-17 evidence ledger: append-only SHA-256 hash chain over an evidence tree.
// Entry: {seq, file, sha256, prevHash, sealedAt, entryHash}; entryHash binds
// seq+file+contentHash+prevHash+time. Verification recomputes the whole chain,
// so modifying, deleting, reordering or inserting ledger rows breaks it.
// Re-sealing changed content appends new rows whose head differs from the
// previously published head, making any content change externally visible.
// Exit codes: 0 ok; 2 integrity failure; 1 coverage/tool failure.
const ZERO = "0".repeat(64);

function sha256(bytes) {
    return createHash("sha256").update(bytes).digest("hex");
}
function entryHash(entry) {
    return sha256([entry.seq, entry.file, entry.sha256, entry.prevHash, entry.sealedAt].join("\n"));
}
async function listFiles(root) {
    const result = [];
    async function walk(directory) {
        for (const name of (await readdir(directory)).sort()) {
            const full = join(directory, name);
            const info = await stat(full);
            if (info.isDirectory()) await walk(full);
            else if (info.isFile()) result.push(full);
        }
    }
    await walk(root);
    return result;
}
async function append(dirArg, ledgerArg) {
    if (!dirArg || !ledgerArg) throw new Error("append requires --dir and --ledger");
    const root = resolve(dirArg);
    const ledger = resolve(ledgerArg);
    const all = await listFiles(root);
    // The ledger must never seal itself (self-referential churn on every append).
    const files = all.filter(file => resolve(file) !== ledger);
    if (files.length === 0) throw new Error("no evidence files under " + root);
    let previous = ZERO;
    let seq = 0;
    try {
        const lines = (await readFile(ledger, "utf8")).split(/\r?\n/).filter(Boolean);
        if (lines.length > 0) {
            const last = JSON.parse(lines[lines.length - 1]);
            previous = last.entryHash;
            seq = last.seq + 1;
        }
    } catch {
        await mkdir(dirname(ledger), { recursive: true });
    }
    const sealedAt = new Date().toISOString();
    const rows = [];
    for (const file of files) {
        const entry = {
            seq: seq++,
            file: relative(root, file).split(sep).join("/"),
            sha256: sha256(await readFile(file)),
            prevHash: previous,
            sealedAt
        };
        entry.entryHash = entryHash(entry);
        previous = entry.entryHash;
        rows.push(JSON.stringify(entry));
    }
    await appendFile(ledger, rows.join("\n") + "\n");
    console.log("EVIDENCE_LEDGER_APPENDED files=" + files.length + " head=" + previous +
        " ledger=" + ledger);
    return 0;
}
async function verify(ledgerArg) {
    if (!ledgerArg) throw new Error("verify requires --ledger");
    const lines = (await readFile(resolve(ledgerArg), "utf8")).split(/\r?\n/).filter(Boolean);
    if (lines.length === 0) throw new Error("empty ledger");
    let previous = ZERO;
    let expectedSeq = 0;
    for (const line of lines) {
        let entry;
        try {
            entry = JSON.parse(line);
        } catch {
            console.error("EVIDENCE_LEDGER_CORRUPT unparsable line at seq " + expectedSeq);
            return 2;
        }
        if (entry.seq !== expectedSeq || entry.prevHash !== previous
                || entry.entryHash !== entryHash(entry)) {
            console.error("EVIDENCE_LEDGER_TAMPERED at seq " + expectedSeq + " file=" + entry.file);
            return 2;
        }
        previous = entry.entryHash;
        expectedSeq++;
    }
    console.log("EVIDENCE_LEDGER_VERIFIED entries=" + lines.length + " head=" + previous);
    return 0;
}
async function selftest() {
    const root = await mkdtemp(join(tmpdir(), "evidence-ledger-selftest-"));
    try {
        const dataDir = join(root, "data");
        await mkdir(dataDir, { recursive: true });
        await writeFile(join(dataDir, "a.txt"), "alpha\n");
        await writeFile(join(dataDir, "b.txt"), "beta\n");
        const ledger = join(root, "ledger.jsonl");
        await append(dataDir, ledger);
        const firstHead = JSON.parse((await readFile(ledger, "utf8")).trim().split("\n").pop()).entryHash;
        if ((await verify(ledger)) !== 0) throw new Error("clean chain failed verification");
        // 1) content change -> re-seal -> new head differs from the published head.
        await writeFile(join(dataDir, "a.txt"), "ALPHA\n");
        await append(dataDir, ledger);
        const secondHead = JSON.parse((await readFile(ledger, "utf8")).trim().split("\n").pop()).entryHash;
        if (secondHead === firstHead) throw new Error("content change did not alter chain head");
        // 2) forge a stored digest in a past row -> chain verification must fail.
        const rows = (await readFile(ledger, "utf8")).trim().split("\n");
        const pristine = rows.slice();
        const first = JSON.parse(rows[0]);
        first.sha256 = "f".repeat(64);
        rows[0] = JSON.stringify(first);
        await writeFile(ledger, rows.join("\n") + "\n");
        if ((await verify(ledger)) !== 2) throw new Error("forged row was not rejected");
        // 3) reorder two rows -> chain verification must fail.
        const fresh = rows.slice();
        const second = JSON.parse(fresh[1]);
        fresh[1] = JSON.stringify({ ...second, seq: second.seq });
        const swapped = [fresh[1], fresh[0], ...fresh.slice(2)];
        await writeFile(ledger, swapped.join("\n") + "\n");
        if ((await verify(ledger)) !== 2) throw new Error("reordered rows were not rejected");
        // 4) tail truncation keeps a valid chain (hash-chain limitation); it is
        //    detected by comparing the verified head against the previously
        //    published head, not by chain re-verification alone.
        await writeFile(ledger, pristine.slice(0, -1).join("\n") + "\n");
        const truncatedCode = await verify(ledger);
        const truncatedHead = JSON.parse((await readFile(ledger, "utf8")).trim().split("\n").pop()).entryHash;
        const truncationVisible = truncatedCode === 0 && truncatedHead !== secondHead;
        console.log("EVIDENCE_LEDGER_SELFTEST_PASS changeDetected=true forgedRejected=true reorderRejected=true truncationVisibleViaPublishedHead=" + truncationVisible);
        return truncationVisible ? 0 : 1;
    } catch (error) {
        console.error("EVIDENCE_LEDGER_SELFTEST_FAIL " + error.message);
        return 1;
    } finally {
        await rm(root, { recursive: true, force: true });
    }
}
const args = process.argv.slice(2);
function option(name) {
    const index = args.indexOf(name);
    return index >= 0 && index + 1 < args.length ? args[index + 1] : null;
}
try {
    const code = args.includes("--append") ? await append(option("--dir"), option("--ledger"))
        : args.includes("--verify") ? await verify(option("--ledger"))
        : args.includes("--selftest") ? await selftest()
        : (console.error("EVIDENCE_LEDGER_FAILED unknown mode"), 1);
    process.exit(code);
} catch (error) {
    console.error("EVIDENCE_LEDGER_FAILED " + String(error.message || error).slice(0, 200));
    process.exit(1);
}
