import { useEffect } from 'react';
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
