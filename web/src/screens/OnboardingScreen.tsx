import { assetUrl } from '../utils/assetUrl';
import React, { useState } from 'react';
import { ArrowRight, Check, Sparkles } from 'lucide-react';
import { FOCUS_PACKS } from '../models/focusPacks';
import { FocusPackKey } from '../models/types';
import { TAG_PALETTE, argbToCssHex, argbWithAlpha } from '../utils/colorCodec';
import { RoutineIcon } from '../utils/routineIcons';

interface OnboardingScreenProps {
  onComplete: (packs: FocusPackKey[]) => void;
}

export const OnboardingScreen: React.FC<OnboardingScreenProps> = ({ onComplete }) => {
  const [selected, setSelected] = useState<FocusPackKey[]>(['BABY_PARENTING']);

  const togglePack = (key: FocusPackKey) => {
    setSelected((prev) =>
      prev.includes(key) ? prev.filter((x) => x !== key) : [...prev, key],
    );
  };

  return (
    <div className="main-scroll" style={{ paddingBottom: 36 }}>
      <div className="page-column">
        <div className="hero-card" style={{ padding: 24 }}>
          <img src={assetUrl('calm-routine-art.jpg')} alt="" className="hero-art-bg" />
          <div className="hero-content col-gap-12">
            <span className="hero-pill" style={{ alignSelf: 'flex-start' }}>
              <Sparkles size={14} />
              Welcome to Cadence
            </span>
            <h1 className="font-display" style={{ fontSize: 28, lineHeight: 1.15 }}>
              Routines that adapt to your day, not the clock.
            </h1>
            <p style={{ margin: 0, opacity: 0.9, fontSize: 14 }}>
              Pick one or more starter packs below. Each pack creates a dedicated Profile with
              flexible timers, linked steps, and tags you can customize anytime.
            </p>
          </div>
        </div>

        <div className="col-gap-12">
          {FOCUS_PACKS.map((pack) => {
            const isSelected = selected.includes(pack.key);
            const swatch = TAG_PALETTE[pack.paletteIndex % TAG_PALETTE.length];
            const hex = argbToCssHex(swatch.colorArgb);
            return (
              <div
                key={pack.key}
                role="button"
                tabIndex={0}
                onClick={() => togglePack(pack.key)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    togglePack(pack.key);
                  }
                }}
                className="card"
                style={{
                  padding: 16,
                  cursor: 'pointer',
                  borderColor: isSelected ? hex : 'var(--card-border)',
                  background: isSelected
                    ? argbWithAlpha(swatch.colorArgb, 0.08)
                    : 'var(--card-surface)',
                }}
              >
                <div className="row-between" style={{ alignItems: 'flex-start' }}>
                  <div className="row-gap-12" style={{ flex: 1 }}>
                    <span
                      style={{
                        width: 44,
                        height: 44,
                        borderRadius: 'var(--r-sm)',
                        background: argbWithAlpha(swatch.colorArgb, 0.16),
                        color: hex,
                        display: 'inline-flex',
                        alignItems: 'center',
                        justifyContent: 'center',
                        flexShrink: 0,
                      }}
                    >
                      <RoutineIcon iconKey={pack.iconKey} size={22} />
                    </span>
                    <div>
                      <div className="font-display" style={{ fontSize: 17, fontWeight: 700 }}>
                        {pack.title}
                      </div>
                      <p className="muted-text" style={{ margin: '2px 0 0', fontSize: 13 }}>
                        {pack.subtitle}
                      </p>
                    </div>
                  </div>
                  <span
                    style={{
                      width: 28,
                      height: 28,
                      borderRadius: '50%',
                      border: `2px solid ${isSelected ? hex : 'var(--outline-variant)'}`,
                      background: isSelected ? hex : 'transparent',
                      color: '#fff',
                      display: 'inline-flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      flexShrink: 0,
                    }}
                  >
                    {isSelected && <Check size={16} />}
                  </span>
                </div>

                <div className="wrap-row" style={{ marginTop: 10 }}>
                  {pack.previewItems.map((item) => (
                    <span key={item} className="count-badge">
                      {item}
                    </span>
                  ))}
                </div>
              </div>
            );
          })}
        </div>

        <div className="row-between" style={{ gap: 12, paddingTop: 4 }}>
          <button
            type="button"
            className="btn btn-text"
            onClick={() => onComplete([])}
          >
            Start Empty
          </button>
          <button
            type="button"
            className="btn btn-primary"
            style={{ flex: 1, maxWidth: 280 }}
            onClick={() => onComplete(selected)}
          >
            <span>
              {selected.length === 0
                ? 'Continue'
                : `Create ${selected.length} Profile${selected.length === 1 ? '' : 's'}`}
            </span>
            <ArrowRight size={18} />
          </button>
        </div>
      </div>
    </div>
  );
};
