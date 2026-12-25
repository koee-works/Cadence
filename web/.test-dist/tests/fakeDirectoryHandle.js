"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.FakeDirectoryHandle = exports.FakeFileHandle = void 0;
const notFound = (name) => new DOMException(`${name} not found`, 'NotFoundError');
const typeMismatch = (name) => new DOMException(`${name} has the wrong kind`, 'TypeMismatchError');
class FakeFileHandle {
    name;
    clock;
    kind = 'file';
    content = '';
    lastModified = 0;
    constructor(name, clock) {
        this.name = name;
        this.clock = clock;
    }
    async getFile() {
        const content = this.content;
        return { text: async () => content, size: content.length, lastModified: this.lastModified };
    }
    async createWritable() {
        let pending = '';
        return {
            write: async (data) => {
                pending += data;
            },
            close: async () => {
                this.content = pending;
                this.lastModified = this.clock();
            },
            abort: async () => undefined,
        };
    }
}
exports.FakeFileHandle = FakeFileHandle;
class FakeDirectoryHandle {
    name;
    clock;
    kind = 'directory';
    children = new Map();
    tick = 1_000;
    constructor(name, clock = () => ++this.tick) {
        this.name = name;
        this.clock = clock;
    }
    async getDirectoryHandle(name, options) {
        const existing = this.children.get(name);
        if (existing) {
            if (existing.kind !== 'directory')
                throw typeMismatch(name);
            return existing;
        }
        if (!options?.create)
            throw notFound(name);
        const dir = new FakeDirectoryHandle(name, this.clock);
        this.children.set(name, dir);
        return dir;
    }
    async getFileHandle(name, options) {
        const existing = this.children.get(name);
        if (existing) {
            if (existing.kind !== 'file')
                throw typeMismatch(name);
            return existing;
        }
        if (!options?.create)
            throw notFound(name);
        const file = new FakeFileHandle(name, this.clock);
        this.children.set(name, file);
        return file;
    }
    async removeEntry(name, _options) {
        if (!this.children.delete(name))
            throw notFound(name);
    }
    async *entries() {
        for (const entry of [...this.children.entries()])
            yield entry;
    }
    /** Test helper: the file at a "/"-separated path, or undefined. */
    file(path) {
        const parts = path.split('/');
        let dir = this;
        for (const part of parts.slice(0, -1)) {
            const next = dir.children.get(part);
            if (!next || next.kind !== 'directory')
                return undefined;
            dir = next;
        }
        const f = dir.children.get(parts[parts.length - 1]);
        return f?.kind === 'file' ? f : undefined;
    }
}
exports.FakeDirectoryHandle = FakeDirectoryHandle;
