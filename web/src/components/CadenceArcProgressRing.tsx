import React from 'react';
import { argbToCssHex } from '../utils/colorCodec';
import { RoutineIcon } from '../utils/routineIcons';

interface CadenceArcProgressRingProps {
  progress: number;
  colorArgb: number;
  iconKey: string;
  size?: number;
  strokeWidth?: number;
  isPaused?: boolean;
  isWaiting?: boolean;
}

export const CadenceArcProgressRing: React.FC<CadenceArcProgressRingProps> = ({
  progress,
  colorArgb,
  iconKey,
  size = 56,
  strokeWidth = 5,
  isPaused = false,
  isWaiting = false,
}) => {
  const accentColor = isPaused
    ? 'var(--outline)'
    : isWaiting
      ? 'var(--tertiary)'
      : argbToCssHex(colorArgb);

  const clamped = isPaused ? 0 : Math.max(0, Math.min(1, progress));
  const radius = (size - strokeWidth) / 2;
  const circumference = 2 * Math.PI * radius;
  const dashOffset = circumference * (1 - clamped);
  const center = size / 2;

  return (
    <div
      style={{
        width: size,
        height: size,
        position: 'relative',
        display: 'inline-flex',
        alignItems: 'center',
        justifyContent: 'center',
        flexShrink: 0,
      }}
    >
      <svg
        width={size}
        height={size}
        viewBox={`0 0 ${size} ${size}`}
        style={{ position: 'absolute', inset: 0, transform: 'rotate(-90deg)' }}
        aria-hidden="true"
      >
        <circle
          cx={center}
          cy={center}
          r={radius}
          fill="none"
          stroke={isPaused ? 'var(--surface-variant)' : accentColor}
          strokeOpacity={isPaused ? 0.5 : 0.18}
          strokeWidth={strokeWidth}
        />
        {clamped > 0 && (
          <circle
            cx={center}
            cy={center}
            r={radius}
            fill="none"
            stroke={accentColor}
            strokeWidth={strokeWidth}
            strokeLinecap="round"
            strokeDasharray={circumference}
            strokeDashoffset={dashOffset}
            style={{ transition: 'stroke-dashoffset var(--motion-medium) var(--motion-ease)' }}
          />
        )}
      </svg>
      <div
        style={{
          width: size - strokeWidth * 2 - 4,
          height: size - strokeWidth * 2 - 4,
          borderRadius: '50%',
          background: isPaused ? 'var(--surface-container)' : `${accentColor}1E`,
          color: accentColor,
          display: 'inline-flex',
          alignItems: 'center',
          justifyContent: 'center',
        }}
      >
        <RoutineIcon iconKey={iconKey} size={Math.max(16, Math.round(size * 0.42))} />
      </div>
    </div>
  );
};
