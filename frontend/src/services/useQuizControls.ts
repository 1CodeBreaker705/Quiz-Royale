import { useCallback, useEffect, useRef } from 'react';
import type { OptionChoice } from '../types/api';

/**
 * Registers A-D / 1-4 option hotkeys and Enter-to-advance shortcuts while ignoring form controls
 * and browser modifier combinations.
 */
export function useQuizHotkeys({
  enabled,
  canNext,
  onSelect,
  onNext,
}: {
  enabled: boolean;
  canNext: boolean;
  onSelect: (opt: OptionChoice) => void;
  onNext: () => void;
}) {
  useEffect(() => {
    if (!enabled) return;

    const onKeyDown = (e: KeyboardEvent) => {
      if (e.ctrlKey || e.metaKey || e.altKey) return;
      const target = e.target as HTMLElement | null;
      if (target && (target.tagName === 'INPUT' || target.tagName === 'TEXTAREA' || target.tagName === 'SELECT')) {
        return;
      }

      const key = e.key.toUpperCase();
      if (key === 'A' || key === '1') onSelect('A');
      else if (key === 'B' || key === '2') onSelect('B');
      else if (key === 'C' || key === '3') onSelect('C');
      else if (key === 'D' || key === '4') onSelect('D');
      else if (e.key === 'Enter' && canNext) {
        e.preventDefault();
        onNext();
      }
    };

    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [enabled, canNext, onSelect, onNext]);
}

/**
 * Serializes per-question server submissions in a FIFO promise chain so Next Question transitions
 * immediately in the UI while answer locking and recording complete sequentially in the background.
 */
export function useSerializedStepQueue() {
  const queueRef = useRef<Promise<void>>(Promise.resolve());
  const pendingCountRef = useRef<number>(0);
  const generationRef = useRef<number>(0);

  const resetQueue = useCallback(() => {
    generationRef.current += 1;
    pendingCountRef.current = 0;
    queueRef.current = Promise.resolve();
    return generationRef.current;
  }, []);

  const hasPending = useCallback(() => pendingCountRef.current > 0, []);

  const getGeneration = useCallback(() => generationRef.current, []);

  const awaitQueue = useCallback(() => queueRef.current.catch(() => {}), []);

  const enqueueStep = useCallback(
    <T>(
      task: () => Promise<T>,
      handlers: {
        onSuccess: (result: T) => boolean | void;
        onFailure: (err: unknown) => Promise<void> | void;
      }
    ) => {
      const generation = generationRef.current;
      pendingCountRef.current += 1;
      queueRef.current = queueRef.current.then(async () => {
        if (generationRef.current !== generation) return;
        try {
          const result = await task();
          if (generationRef.current !== generation) return;
          pendingCountRef.current = Math.max(0, pendingCountRef.current - 1);
          const stopQueue = handlers.onSuccess(result);
          if (stopQueue) {
            generationRef.current += 1;
            pendingCountRef.current = 0;
          }
        } catch (err) {
          if (generationRef.current !== generation) return;
          generationRef.current += 1;
          pendingCountRef.current = 0;
          await handlers.onFailure(err);
        }
      });
    },
    []
  );

  return { resetQueue, hasPending, getGeneration, awaitQueue, enqueueStep };
}
