/**
 * A minimal in-memory stand-in for the File System Access API's directory and file
 * handles: enough of getDirectoryHandle, getFileHandle, entries, removeEntry, getFile and
 * createWritable for FileSystemSyncFolder. Writes become visible only when the writable
 * closes, as in browsers.
 */
type Node = FakeDirectoryHandle | FakeFileHandle;

const notFound = (name: string) => new DOMException(`${name} not found`, 'NotFoundError');
const typeMismatch = (name: string) => new DOMException(`${name} has the wrong kind`, 'TypeMismatchError');

export class FakeFileHandle {
  readonly kind = 'file' as const;
  content = '';
  lastModified = 0;
  constructor(readonly name: string, private readonly clock: () => number) {}

  async getFile() {
    const content = this.content;
    return { text: async () => content, size: content.length, lastModified: this.lastModified };
  }

  async createWritable() {
    let pending = '';
    return {
      write: async (data: string) => {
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

export class FakeDirectoryHandle {
  readonly kind = 'directory' as const;
  readonly children = new Map<string, Node>();
  private tick = 1_000;
  constructor(
    readonly name: string,
    private readonly clock: () => number = () => ++this.tick,
  ) {}

  async getDirectoryHandle(name: string, options?: { create?: boolean }): Promise<FakeDirectoryHandle> {
    const existing = this.children.get(name);
    if (existing) {
      if (existing.kind !== 'directory') throw typeMismatch(name);
      return existing;
    }
    if (!options?.create) throw notFound(name);
    const dir = new FakeDirectoryHandle(name, this.clock);
    this.children.set(name, dir);
    return dir;
  }

  async getFileHandle(name: string, options?: { create?: boolean }): Promise<FakeFileHandle> {
    const existing = this.children.get(name);
    if (existing) {
      if (existing.kind !== 'file') throw typeMismatch(name);
      return existing;
    }
    if (!options?.create) throw notFound(name);
    const file = new FakeFileHandle(name, this.clock);
    this.children.set(name, file);
    return file;
  }

  async removeEntry(name: string, _options?: { recursive?: boolean }): Promise<void> {
    if (!this.children.delete(name)) throw notFound(name);
  }

  async *entries(): AsyncGenerator<[string, Node]> {
    for (const entry of [...this.children.entries()]) yield entry;
  }

  /** Test helper: the file at a "/"-separated path, or undefined. */
  file(path: string): FakeFileHandle | undefined {
    const parts = path.split('/');
    let dir: FakeDirectoryHandle = this;
    for (const part of parts.slice(0, -1)) {
      const next = dir.children.get(part);
      if (!next || next.kind !== 'directory') return undefined;
      dir = next;
    }
    const f = dir.children.get(parts[parts.length - 1]);
    return f?.kind === 'file' ? f : undefined;
  }
}
