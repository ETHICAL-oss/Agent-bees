import { AssetCategory, PartialDownload, StoredAsset } from "../types/agentBee";

const DB_NAME = "agent_bee_storage";
const DB_VERSION = 1;
const STORE_ASSETS = "assets";
const STORE_PARTIALS = "partials";

function openDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(STORE_ASSETS)) {
        db.createObjectStore(STORE_ASSETS, { keyPath: "id" });
      }
      if (!db.objectStoreNames.contains(STORE_PARTIALS)) {
        db.createObjectStore(STORE_PARTIALS, { keyPath: "id" });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

export async function listStoredAssets(): Promise<StoredAsset[]> {
  const db = await openDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_ASSETS, "readonly");
    const store = tx.objectStore(STORE_ASSETS);
    const req = store.getAll();
    req.onsuccess = () => resolve((req.result as StoredAsset[]).sort((a, b) => b.installedAt - a.installedAt));
    req.onerror = () => reject(req.error);
  });
}

export async function saveStoredAsset(asset: StoredAsset): Promise<void> {
  const db = await openDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_ASSETS, "readwrite");
    tx.objectStore(STORE_ASSETS).put(asset);
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error);
  });
}

export async function setActiveStoredAsset(category: AssetCategory, activeId: string | null): Promise<void> {
  const all = await listStoredAssets();
  const db = await openDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_ASSETS, "readwrite");
    const store = tx.objectStore(STORE_ASSETS);
    for (const item of all) {
      if (item.category === category) {
        store.put({ ...item, isActive: activeId !== null && item.id === activeId });
      }
    }
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error);
  });
}

export async function deleteStoredAsset(id: string): Promise<void> {
  const db = await openDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_ASSETS, "readwrite");
    tx.objectStore(STORE_ASSETS).delete(id);
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error);
  });
}

export async function getPartialDownload(id: string): Promise<PartialDownload | undefined> {
  const db = await openDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_PARTIALS, "readonly");
    const req = tx.objectStore(STORE_PARTIALS).get(id);
    req.onsuccess = () => resolve(req.result as PartialDownload | undefined);
    req.onerror = () => reject(req.error);
  });
}

export async function savePartialDownload(partial: PartialDownload): Promise<void> {
  const db = await openDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_PARTIALS, "readwrite");
    tx.objectStore(STORE_PARTIALS).put(partial);
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error);
  });
}

export async function deletePartialDownload(id: string): Promise<void> {
  const db = await openDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_PARTIALS, "readwrite");
    tx.objectStore(STORE_PARTIALS).delete(id);
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error);
  });
}
