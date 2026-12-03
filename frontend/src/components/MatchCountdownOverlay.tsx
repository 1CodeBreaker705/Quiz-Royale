import { useCallback, useEffect, useRef, useState } from 'react';
import { ui } from './ui';

interface MatchCountdownOverlayProps {
  count: 3 | 2 | 1;
  title: string;
  subtitle: string;
  accentLabel?: string;
}

export function useLaunchCountdown(stepMs = 550) {
  const [countdown, setCountdown] = useState<3 | 2 | 1 | null>(null);
  const runIdRef = useRef(0);
  const timersRef = useRef<number[]>([]);

  const cancelCountdown = useCallback(() => {
    runIdRef.current += 1;
    timersRef.current.forEach((id) => window.clearTimeout(id));
    timersRef.current = [];
    setCountdown(null);
  }, []);

  const startCountdown = useCallback((): Promise<boolean> => {
    cancelCountdown();
    const myRunId = runIdRef.current;
    setCountdown(3);

    return new Promise((resolve) => {
      const t2 = window.setTimeout(() => {
        if (runIdRef.current === myRunId) setCountdown(2);
      }, stepMs);
      const t1 = window.setTimeout(() => {
        if (runIdRef.current === myRunId) setCountdown(1);
      }, stepMs * 2);
      const done = window.setTimeout(() => {
        if (runIdRef.current === myRunId) {
          setCountdown(null);
          timersRef.current = [];
          resolve(true);
        } else {
          resolve(false);
        }
      }, stepMs * 3);
      timersRef.current = [t2, t1, done];
    });
  }, [cancelCountdown, stepMs]);

  useEffect(() => cancelCountdown, [cancelCountdown]);

  return { countdown, startCountdown, cancelCountdown };
}

export function MatchCountdownOverlay({ count, title, subtitle, accentLabel }: MatchCountdownOverlayProps) {
  return (
    <main className={ui.pageNarrow}>
      <section className={`${ui.card} grid justify-items-center gap-5 py-12 text-center`} role="status" aria-live="polite">
        {accentLabel && (
          <span className={`${ui.badgeBase} ${ui.badgeAccent} font-mono text-xs uppercase tracking-[0.08em]`}>
            {accentLabel}
          </span>
        )}

        <div className="relative grid h-28 w-28 place-items-center rounded-full border-2 border-[#7c3aed]/35 bg-[#f5f3ff] shadow-[0_0_32px_rgba(124,58,237,0.18)] dark:border-purple-400/40 dark:bg-purple-500/15 dark:shadow-[0_0_36px_rgba(168,85,247,0.28)]">
          <span className="font-mono text-6xl font-black tracking-tight text-[#6d28d9] tabular-nums dark:text-purple-200">
            {count}
          </span>
        </div>

        <div className="grid gap-1.5">
          <h1 className="m-0 text-2xl font-extrabold tracking-[-0.02em]">{title}</h1>
          <p className="m-0 text-sm text-[#5d5368] dark:text-[#afa4be]">{subtitle}</p>
        </div>

        <div className="flex items-center gap-2.5" aria-hidden="true">
          {([3, 2, 1] as const).map((step) => {
            const active = count === step;
            const passed = count < step;
            return (
              <span
                key={step}
                className={`h-2.5 rounded-full transition-all duration-300 ${
                  active
                    ? 'w-9 bg-[#7c3aed] dark:bg-purple-400'
                    : passed
                      ? 'w-2.5 bg-[#a78bfa] dark:bg-purple-500/60'
                      : 'w-2.5 bg-[#e5dced] dark:bg-[#2e253e]'
                }`}
              />
            );
          })}
        </div>
      </section>
    </main>
  );
}
