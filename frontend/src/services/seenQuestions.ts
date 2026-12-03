import type { Category, Difficulty } from '../types/api';

const KEY_PREFIX = 'qr_seen_questions_';
const MAX_RECORDED_GAMES = 25;

interface StoredSeenState {
  buckets: Record<string, number[]>;
  recordedGames: string[];
}

function storageKey(userId: number): string {
  return `${KEY_PREFIX}${userId}`;
}

function removeKeysByPrefix(storage: Storage, keyPrefix: string): void {
  for (let i = storage.length - 1; i >= 0; i--) {
    const key = storage.key(i);
    if (key && key.startsWith(keyPrefix)) {
      storage.removeItem(key);
    }
  }
}

export function makeSeenBucketKey(
  category: Category | null | undefined,
  difficulty: Difficulty | null | undefined
): string {
  return `${category || 'MIXED'}:${difficulty || 'ALL'}`;
}

function readState(userId: number): StoredSeenState {
  try {
    // Purge any stale localStorage seen keys left from older builds so closed tabs keep zero leftovers
    removeKeysByPrefix(localStorage, KEY_PREFIX);
    const raw = sessionStorage.getItem(storageKey(userId));
    if (!raw) return { buckets: {}, recordedGames: [] };
    const parsed = JSON.parse(raw) as Partial<StoredSeenState>;
    return {
      buckets: parsed?.buckets && typeof parsed.buckets === 'object' ? parsed.buckets : {},
      recordedGames: Array.isArray(parsed?.recordedGames) ? parsed.recordedGames : [],
    };
  } catch {
    return { buckets: {}, recordedGames: [] };
  }
}

function writeState(userId: number, state: StoredSeenState): void {
  try {
    sessionStorage.setItem(storageKey(userId), JSON.stringify(state));
  } catch {
    // ignore storage quota issues cleanly
  }
}

export function getSeenQuestionIds(
  userId: number | undefined,
  category: Category | null | undefined,
  difficulty: Difficulty | null | undefined
): number[] {
  if (!userId) return [];
  const state = readState(userId);
  const bucket = state.buckets[makeSeenBucketKey(category, difficulty)];
  return Array.isArray(bucket) ? bucket : [];
}

/**
 * Records played question IDs per `(category, difficulty)` bucket once per `gameKey` inside `sessionStorage`.
 * Because `sessionStorage` is tab-scoped, closing the tab automatically frees all stored IDs; when a bucket
 * wraps around after exhausting all unseen questions, resets that bucket cleanly to the latest batch.
 */
export function recordSeenQuestionIds(
  userId: number | undefined,
  category: Category | null | undefined,
  difficulty: Difficulty | null | undefined,
  questionIds: Array<number | undefined | null>,
  gameKey: string
): void {
  if (!userId || !gameKey) return;
  const cleanIds = Array.from(
    new Set(questionIds.filter((id): id is number => typeof id === 'number' && Number.isFinite(id)))
  );
  if (cleanIds.length === 0) return;

  const state = readState(userId);
  if (state.recordedGames.includes(gameKey)) {
    return;
  }

  const bucketKey = makeSeenBucketKey(category, difficulty);
  const prev = Array.isArray(state.buckets[bucketKey]) ? state.buckets[bucketKey] : [];
  const prevSet = new Set(prev);
  const wrappedToRandom = cleanIds.some((id) => prevSet.has(id));

  state.buckets[bucketKey] = wrappedToRandom ? cleanIds : Array.from(new Set([...prev, ...cleanIds]));
  state.recordedGames = [...state.recordedGames.slice(-(MAX_RECORDED_GAMES - 1)), gameKey];
  writeState(userId, state);
}

export function clearSeenQuestionIds(userId?: number): void {
  try {
    if (userId) {
      sessionStorage.removeItem(storageKey(userId));
      localStorage.removeItem(storageKey(userId));
      return;
    }
    removeKeysByPrefix(sessionStorage, KEY_PREFIX);
    removeKeysByPrefix(localStorage, KEY_PREFIX);
  } catch {
    // ignore storage failures
  }
}
