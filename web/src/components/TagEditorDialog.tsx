import React, { useState } from 'react';
import { Check, X } from 'lucide-react';
import { Tag } from '../models/types';
import { TAG_PALETTE } from '../utils/colorCodec';
import { CategorizedIconPicker } from './CategorizedIconPicker';

interface TagEditorDialogProps {
  existing: Tag | null;
  onDismiss: () => void;
  onSave: (name: string, colorArgb: number, iconKey: string) => void;
}

export const TagEditorDialog: React.FC<TagEditorDialogProps> = ({
  existing,
  onDismiss,
  onSave,
}) => {
  const [name, setName] = useState(existing?.name ?? '');
  const [colorArgb, setColorArgb] = useState(
    existing?.colorArgb ?? TAG_PALETTE[0].colorArgb,
  );
  const [iconKey, setIconKey] = useState(existing?.iconKey ?? 'label');

  return (
    <div
      className="modal-backdrop"
      role="dialog"
      aria-modal="true"
      aria-label={existing ? 'Edit Tag' : 'Create Tag'}
    >
      <div className="modal-panel">
        <div className="row-between">
          <h3 className="font-display" style={{ fontSize: 20 }}>
            {existing ? 'Edit Tag' : 'Create Tag'}
          </h3>
          <button type="button" className="icon-btn" onClick={onDismiss} aria-label="Close">
            <X size={20} />
          </button>
        </div>

        <div>
          <label className="field-label" htmlFor="tag-name-input">
            Tag name
          </label>
          <input
            id="tag-name-input"
            type="text"
            className="input-control"
            value={name}
            onChange={(e) => setName(e.target.value)}
            placeholder="e.g., Baby Care, Deep Work, Night Shift"
            maxLength={120}
          />
        </div>

        <div>
          <span className="field-label">Color swatch</span>
          <div className="wrap-row">
            {TAG_PALETTE.map((swatch) => {
              const selected = swatch.colorArgb === colorArgb;
              return (
                <button
                  key={swatch.name}
                  type="button"
                  onClick={() => setColorArgb(swatch.colorArgb)}
                  title={swatch.name}
                  aria-label={`${swatch.name} color`}
                  style={{
                    width: 36,
                    height: 36,
                    borderRadius: '50%',
                    background: swatch.hex,
                    border: selected ? '3px solid var(--on-surface)' : '2px solid transparent',
                    display: 'inline-flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    color: '#fff',
                  }}
                >
                  {selected && <Check size={16} />}
                </button>
              );
            })}
          </div>
        </div>

        <CategorizedIconPicker
          selectedIconKey={iconKey}
          accentColorArgb={colorArgb}
          onSelectIcon={setIconKey}
        />

        <div className="row-between" style={{ justifyContent: 'flex-end', gap: 10 }}>
          <button type="button" className="btn btn-text" onClick={onDismiss}>
            Cancel
          </button>
          <button
            type="button"
            className="btn btn-primary"
            disabled={!name.trim()}
            onClick={() => onSave(name.trim(), colorArgb, iconKey)}
          >
            {existing ? 'Save Tag' : 'Create Tag'}
          </button>
        </div>
      </div>
    </div>
  );
};
