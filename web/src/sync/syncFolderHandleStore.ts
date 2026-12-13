/**
 * Keeps the picked sync folder's handle in IndexedDB. Handles can't be stored in
 * localStorage, but browsers let IndexedDB keep them between visits.
 */
const DB_NAME = 'cadence-folder-sync';
const STORE = 'handles';
const KEY = 'sync-folder';

function openDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, 1);
    req.onupgradeneeded = () => req.result.createObjectStore(STORE);
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

async function withStore<T>(
  mode: IDBTransactionMode,
  run: (store: IDBObjectStore) => IDBRequest<T>,
): Promise<T> {
  const db = await openDb();
  try {
    return await new Promise<T>((resolve, reject) => {
      const req = run(db.transaction(STORE, mode).objectStore(STORE));
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => reject(req.error);
    });
  } finally {
    db.close();
  }
}

export async function loadSyncFolderHandle(): Promise<FileSystemDirectoryHandle | null> {
  if (typeof indexedDB === 'undefined') return null;
  try {
    const handle = await withStore('readonly', (s) => s.get(KEY));
    return (handle as FileSystemDirectoryHandle | undefined) ?? null;
  } catch {
    return null;
  }
}

export async function saveSyncFolderHandle(handle: FileSystemDirectoryHandle): Promise<void> {
  await withStore('readwrite', (s) => s.put(handle, KEY));
}

export async function clearSyncFolderHandle(): Promise<void> {
  await withStore('readwrite', (s) => s.delete(KEY));
}
