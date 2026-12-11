import React, { useMemo, useState } from 'react';
import {
  ICON_CATEGORIES,
  IconCategory,
  ROUTINE_ICON_CHOICES,
  RoutineIcon,
  iconLabelFor,
} from '../utils/routineIcons';
import { argbToCssHex, argbWithAlpha } from '../utils/colorCodec';

interface CategorizedIconPickerProps {
  selectedIconKey: string;
  accentColorArgb: number;
  onSelectIcon: (iconKey: string) => void;
}

export const CategorizedIconPicker: React.FC<CategorizedIconPickerProps> = ({
  selectedIconKey,
  accentColorArgb,
  onSelectIcon,
}) => {
  const initialCategory = useMemo<IconCategory>(() => {
    return (
      ROUTINE_ICON_CHOICES.find((c) => c.key === selectedIconKey)?.category ?? 'CARE'
    );
  }, [selectedIconKey]);

  const [category, setCategory] = useState<IconCategory>(initialCategory);

  const filtered = useMemo(
    () => ROUTINE_ICON_CHOICES.filter((c) => c.category === category),
    [category],
  );

  const accentHex = argbToCssHex(accentColorArgb);

  return (
    <div className="col-gap-8">
      <div className="row-between">
        <span className="field-label" style={{ marginBottom: 0 }}>
          Icon ({iconLabelFor(selectedIconKey)})
        </span>
      </div>
      <div className="filter-strip" role="tablist" aria-label="Icon categories">
        {ICON_CATEGORIES.map((cat) => {
          const active = cat.key === category;
          return (
            <button
              key={cat.key}
              type="button"
              role="tab"
              aria-selected={active}
              onClick={() => setCategory(cat.key)}
              className="btn btn-sm"
              style={{
                background: active ? 'var(--primary-container)' : 'var(--surface-container)',
                color: active ? 'var(--on-primary-container)' : 'var(--on-surface-variant)',
                minHeight: 34,
                padding: '0 12px',
              }}
            >
              {cat.label}
            </button>
          );
        })}
      </div>
      <div
        style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(4, minmax(0, 1fr))',
          gap: 8,
        }}
      >
        {filtered.map((choice) => {
          const isSelected = choice.key === selectedIconKey;
          return (
            <button
              key={choice.key}
              type="button"
              onClick={() => onSelectIcon(choice.key)}
              aria-label={choice.label}
              title={choice.label}
              style={{
                minHeight: 58,
                padding: '6px 4px',
                borderRadius: 'var(--r-sm)',
                border: `1.5px solid ${isSelected ? accentHex : 'var(--card-border)'}`,
                background: isSelected
                  ? argbWithAlpha(accentColorArgb, 0.16)
                  : 'var(--surface-low)',
                color: isSelected ? accentHex : 'var(--on-surface)',
                display: 'flex',
                flexDirection: 'column',
                alignItems: 'center',
                justifyContent: 'center',
                gap: 4,
              }}
            >
              <RoutineIcon iconKey={choice.key} size={20} />
              <span
                style={{
                  fontSize: 10,
                  fontWeight: 600,
                  lineHeight: 1.1,
                  textAlign: 'center',
                  maxWidth: '100%',
                  overflow: 'hidden',
                  textOverflow: 'ellipsis',
                  whiteSpace: 'nowrap',
                }}
              >
                {choice.label}
              </span>
            </button>
          );
        })}
      </div>
    </div>
  );
};
