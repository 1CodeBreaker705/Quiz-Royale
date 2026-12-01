import { X } from 'lucide-react';
import { ui } from './ui';

export interface ToastItem {
  id: number;
  kind: 'info' | 'success' | 'warn' | 'error';
  text: string;
}

const ALERT_BY_KIND: Record<ToastItem['kind'], string> = {
  info: ui.badgeAccent,
  success: ui.badgeSuccess,
  warn: ui.badgeWarn,
  error: ui.badgeDanger,
};

export function ToastBanner({
  toasts,
  onDismiss,
}: {
  toasts: ToastItem[];
  onDismiss: (id: number) => void;
}) {
  if (toasts.length === 0) return null;

  return (
    <div className="fixed right-5 bottom-5 z-50 grid w-[calc(100vw-40px)] max-w-[360px] gap-2" role="status" aria-live="polite">
      {toasts.map((toast) => (
        <div key={toast.id} className={`${ui.alertBase} ${ALERT_BY_KIND[toast.kind]} font-medium shadow-md`}>
          <span>{toast.text}</span>
          <button
            type="button"
            onClick={() => onDismiss(toast.id)}
            className="inline-flex shrink-0 cursor-pointer border-0 bg-transparent p-0.5 text-current"
            aria-label="Dismiss notification"
          >
            <X size={15} />
          </button>
        </div>
      ))}
    </div>
  );
}
