import React, { useId } from 'react';

/**
 * A square icon-only button with a real tooltip on hover and keyboard focus (not `title`).
 * The tooltip text is also the accessible name.
 */
export const TooltipIconButton: React.FC<{
  label: string;
  onClick: () => void;
  children: React.ReactNode;
}> = ({ label, onClick, children }) => {
  const id = useId();
  return (
    <span className="tooltip-anchor">
      <button type="button" className="icon-btn icon-btn-44" aria-label={label} aria-describedby={id} onClick={onClick}>
        {children}
      </button>
      <span role="tooltip" id={id} className="tooltip">
        {label}
      </span>
    </span>
  );
};
