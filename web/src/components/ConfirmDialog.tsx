import React, { useEffect, useRef } from 'react';

/**
 * Confirmation for a destructive action: names the thing, uses a destructive verb, focuses
 * Cancel first, closes on Escape, keeps Tab inside, and returns focus to the trigger.
 */
export const ConfirmDialog: React.FC<{
  title: string;
  body: string;
  confirmLabel: string;
  onConfirm: () => void;
  onCancel: () => void;
}> = ({ title, body, confirmLabel, onConfirm, onCancel }) => {
  const panelRef = useRef<HTMLDivElement>(null);
  const cancelRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    const trigger = document.activeElement as HTMLElement | null;
    cancelRef.current?.focus();
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault();
        onCancel();
      } else if (e.key === 'Tab' && panelRef.current) {
        const focusables = panelRef.current.querySelectorAll<HTMLElement>('button');
        const first = focusables[0];
        const last = focusables[focusables.length - 1];
        if (e.shiftKey && document.activeElement === first) {
          e.preventDefault();
          last.focus();
        } else if (!e.shiftKey && document.activeElement === last) {
          e.preventDefault();
          first.focus();
        }
      }
    };
    document.addEventListener('keydown', onKey);
    return () => {
      document.removeEventListener('keydown', onKey);
      trigger?.focus?.();
    };
  }, [onCancel]);

  return (
    <div className="modal-backdrop" role="alertdialog" aria-modal="true" aria-labelledby="confirm-title" aria-describedby="confirm-body">
      <div className="modal-panel" ref={panelRef}>
        <h3 id="confirm-title" className="font-display" style={{ fontSize: 20 }}>
          {title}
        </h3>
        <p id="confirm-body" className="muted-text" style={{ margin: 0 }}>
          {body}
        </p>
        <div className="row-between" style={{ justifyContent: 'flex-end', gap: 8 }}>
          <button ref={cancelRef} type="button" className="btn btn-text" onClick={onCancel}>
            Cancel
          </button>
          <button type="button" className="btn btn-danger" onClick={onConfirm}>
            {confirmLabel}
          </button>
        </div>
      </div>
    </div>
  );
};
