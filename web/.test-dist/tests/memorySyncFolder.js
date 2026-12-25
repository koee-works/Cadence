"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.MemorySyncFolder = void 0;
/**
 * An in-memory SyncFolder for tests. All devices share one instance, as if the sync
 * client delivered every change instantly; tests add conflicted copies and partial files
 * by hand to simulate what real clients do.
 */
class MemorySyncFolder {
    files = new Map();
    dirs = new Set();
    reads = [];
    writes = [];
    clock = 1_000;
    put(path, content, modifiedMillis = ++this.clock) {
        this.files.set(path, { content, modifiedMillis });
        const parts = path.split('/');
        for (let i = 1; i < parts.length; i++)
            this.dirs.add(parts.slice(0, i).join('/'));
    }
    async list(dir) {
        const prefix = dir ? `${dir}/` : '';
        const out = new Map();
        for (const [path, f] of this.files) {
            if (!path.startsWith(prefix))
                continue;
            const rest = path.slice(prefix.length);
            const [head, ...tail] = rest.split('/');
            out.set(head, {
                name: head,
                isDirectory: tail.length > 0,
                modifiedMillis: f.modifiedMillis,
                size: tail.length > 0 ? 0 : f.content.length,
            });
        }
        for (const d of this.dirs) {
            if (!d.startsWith(prefix))
                continue;
            const head = d.slice(prefix.length).split('/')[0];
            if (head && !out.has(head))
                out.set(head, { name: head, isDirectory: true, modifiedMillis: 0, size: 0 });
        }
        return [...out.values()];
    }
    async read(path) {
        this.reads.push(path);
        return this.files.get(path)?.content ?? null;
    }
    async writeAtomic(path, content) {
        this.writes.push(path);
        this.put(path, content);
    }
    async move(from, to) {
        const f = this.files.get(from);
        if (!f)
            throw new Error(`move: ${from} does not exist`);
        this.files.delete(from);
        this.put(to, f.content, f.modifiedMillis);
    }
    async remove(path) {
        this.files.delete(path);
        for (const p of [...this.files.keys()])
            if (p.startsWith(`${path}/`))
                this.files.delete(p);
        for (const d of [...this.dirs])
            if (d === path || d.startsWith(`${path}/`))
                this.dirs.delete(d);
    }
    async ensureDir(path) {
        const parts = path.split('/');
        for (let i = 1; i <= parts.length; i++)
            this.dirs.add(parts.slice(0, i).join('/'));
    }
    names(dir) {
        const prefix = `${dir}/`;
        return [...this.files.keys()].filter((p) => p.startsWith(prefix)).map((p) => p.slice(prefix.length)).sort();
    }
}
exports.MemorySyncFolder = MemorySyncFolder;
