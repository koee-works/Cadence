/**
 * SyncFolder over a folder the user picked with the File System Access API
 * (`showDirectoryPicker`). Only Chromium desktop browsers (Chrome, Edge, Opera, Brave)
 * support it; use `isFolderSyncSupported()` before offering folder sync.
 *
 * `createWritable()` writes to a hidden swap file and replaces the target when the stream
 * closes, so other devices never read a half-written file.
 */
import type { FolderEntry, SyncFolder } from './folderSyncEngine';

// Permission methods aren't in TypeScript's DOM types yet.
type PermissionMode = { mode: 'read' | 'readwrite' };
type PermissionResult = 'granted' | 'denied' | 'prompt';
interface PermissionedHandle {
  queryPermission?(descriptor: PermissionMode): Promise<PermissionResult>;
  requestPermission?(descriptor: PermissionMode): Promise<PermissionResult>;
}

declare global {
  interface Window {
    showDirectoryPicker?(options?: {
      id?: string;
      mode?: 'read' | 'readwrite';
      startIn?: string;
    }): Promise<FileSystemDirectoryHandle>;
  }
}

export function isFolderSyncSupported(): boolean {
  return typeof window !== 'undefined' && typeof window.showDirectoryPicker === 'function';
}

/** Asks the user to pick a folder. Must be called from a click or key press. */
export async function pickSyncFolder(): Promise<FileSystemDirectoryHandle> {
  if (!window.showDirectoryPicker) {
    throw new Error('This browser can’t open folders. Use Chrome or Edge on a computer.');
  }
  return window.showDirectoryPicker({ id: 'cadence-sync-folder', mode: 'readwrite' });
}

/** Current read/write permission for a stored folder handle. */
export async function folderPermission(handle: FileSystemDirectoryHandle): Promise<PermissionResult> {
  const h = handle as unknown as PermissionedHandle;
  if (!h.queryPermission) return 'granted';
  return h.queryPermission({ mode: 'readwrite' });
}

/** Asks for read/write permission again. Must be called from a click or key press. */
export async function requestFolderPermission(
  handle: FileSystemDirectoryHandle,
): Promise<PermissionResult> {
  const h = handle as unknown as PermissionedHandle;
  if (!h.requestPermission) return 'granted';
  return h.requestPermission({ mode: 'readwrite' });
}

const segments = (path: string) => path.split('/').filter(Boolean);

function isNotFound(err: unknown): boolean {
  return (
    err instanceof DOMException &&
    (err.name === 'NotFoundError' || err.name === 'TypeMismatchError')
  );
}

export class FileSystemSyncFolder implements SyncFolder {
  constructor(private readonly root: FileSystemDirectoryHandle) {}

  /** The folder at `path`, or null if any part is missing (or create it). */
  private async dir(path: string, create: boolean): Promise<FileSystemDirectoryHandle | null> {
    let current = this.root;
    for (const segment of segments(path)) {
      try {
        current = await current.getDirectoryHandle(segment, { create });
      } catch (err) {
        if (!create && isNotFound(err)) return null;
        throw err;
      }
    }
    return current;
  }

  private split(path: string): { parent: string; name: string } {
    const parts = segments(path);
    const name = parts.pop();
    if (!name) throw new Error(`Invalid path: "${path}"`);
    return { parent: parts.join('/'), name };
  }

  async list(dir: string): Promise<FolderEntry[]> {
    const folder = await this.dir(dir, false);
    if (!folder) return [];
    const out: FolderEntry[] = [];
    for await (const [name, handle] of folder.entries()) {
      if (handle.kind === 'directory') {
        out.push({ name, isDirectory: true, modifiedMillis: 0, size: 0 });
      } else {
        const file = await (handle as FileSystemFileHandle).getFile();
        out.push({ name, isDirectory: false, modifiedMillis: file.lastModified, size: file.size });
      }
    }
    return out;
  }

  async read(path: string): Promise<string | null> {
    const { parent, name } = this.split(path);
    const folder = await this.dir(parent, false);
    if (!folder) return null;
    try {
      const handle = await folder.getFileHandle(name);
      return await (await handle.getFile()).text();
    } catch (err) {
      if (isNotFound(err)) return null;
      throw err;
    }
  }

  async writeAtomic(path: string, content: string): Promise<void> {
    const { parent, name } = this.split(path);
    const folder = (await this.dir(parent, true))!;
    const handle = await folder.getFileHandle(name, { create: true });
    const writable = await handle.createWritable();
    try {
      await writable.write(content);
      await writable.close();
    } catch (err) {
      await writable.abort().catch(() => undefined);
      throw err;
    }
  }

  async move(from: string, to: string): Promise<void> {
    const content = await this.read(from);
    if (content === null) throw new Error(`${from} does not exist`);
    // Copy then delete: FileSystemHandle.move() isn't available in every browser.
    await this.writeAtomic(to, content);
    await this.remove(from);
  }

  async remove(path: string): Promise<void> {
    const { parent, name } = this.split(path);
    const folder = await this.dir(parent, false);
    if (!folder) return;
    try {
      await folder.removeEntry(name, { recursive: true });
    } catch (err) {
      if (!isNotFound(err)) throw err;
    }
  }

  async ensureDir(path: string): Promise<void> {
    await this.dir(path, true);
  }
}
