import React from 'react';
import { Tag } from '../models/types';
import { argbToCssHex, argbWithAlpha } from '../utils/colorCodec';
import { RoutineIcon } from '../utils/routineIcons';

interface TagChipPillProps {
  tag: Tag;
  selected?: boolean;
  onClick?: () => void;
  trailingLabel?: string;
}

export const TagChipPill: React.FC<TagChipPillProps> = ({
  tag,
  selected = false,
  onClick,
  trailingLabel,
}) => {
  const hex = argbToCssHex(tag.colorArgb);
  const bg = selected ? argbWithAlpha(tag.colorArgb, 0.24) : argbWithAlpha(tag.colorArgb, 0.11);
  const border = selected ? hex : argbWithAlpha(tag.colorArgb, 0.3);

  const TagEl = onClick ? 'button' : 'span';

  return (
    <TagEl
      type={onClick ? 'button' : undefined}
      onClick={onClick}
      className="tag-chip"
      style={{
        background: bg,
        borderColor: border,
        color: hex,
        cursor: onClick ? 'pointer' : 'default',
      }}
    >
      <RoutineIcon iconKey={tag.iconKey} size={14} />
      <span>#{tag.name}</span>
      {trailingLabel && (
        <span style={{ opacity: 0.85, fontWeight: 700, fontSize: 11 }}>{trailingLabel}</span>
      )}
    </TagEl>
  );
};
