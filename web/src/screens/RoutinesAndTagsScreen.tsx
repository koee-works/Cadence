import React, { useMemo, useState } from 'react';
import {
  Edit3,
  Plus,
  Search,
  Tag as TagIcon,
  Trash2,
} from 'lucide-react';
import { ActiveProfileChip } from '../components/ProfileComponents';
import { TagChipPill } from '../components/TagChipPill';
import { TagEditorDialog } from '../components/TagEditorDialog';
import { Tag } from '../models/types';
import { useCadenceStore } from '../store/useCadenceStore';
import { argbToCssHex, argbWithAlpha } from '../utils/colorCodec';
import { RoutineIcon } from '../utils/routineIcons';
import { formatDurationMinutes, formatRelativeAgo } from '../utils/timeFormatters';

interface RoutinesAndTagsScreenProps {
  onOpenProfileManager: () => void;
  onOpenRoutineDetail: (id: number) => void;
  onOpenRoutineEditor: (id: number | null) => void;
  onOpenTagDetail: (id: number) => void;
}

export const RoutinesAndTagsScreen: React.FC<RoutinesAndTagsScreenProps> = ({
  onOpenProfileManager,
  onOpenRoutineDetail,
  onOpenRoutineEditor,
  onOpenTagDetail,
}) => {
  const { uiState, actions } = useCadenceStore();
  const [tab, setTab] = useState<'ROUTINES' | 'TAGS'>('ROUTINES');
  const [searchQuery, setSearchQuery] = useState('');
  const [editingTag, setEditingTag] = useState<Tag | null>(null);
  const [creatingTag, setCreatingTag] = useState(false);

  const filteredRoutines = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    if (!q) return uiState.routines;
    return uiState.routines.filter(
      (r) =>
        r.routine.name.toLowerCase().includes(q) ||
        r.routine.notes.toLowerCase().includes(q) ||
        r.tags.some((t) => t.name.toLowerCase().includes(q)),
    );
  }, [searchQuery, uiState.routines]);

  const ruleLabel = (ruleType: string, intervalMinutes: number, parentName?: string | null) => {
    switch (ruleType) {
      case 'AFTER_COMPLETION':
        return `${formatDurationMinutes(intervalMinutes)} after completion`;
      case 'DAILY_LOOP':
        return `Daily loop (${formatDurationMinutes(intervalMinutes)})`;
      case 'AFTER_DEPENDENCY':
        return parentName ? `After ${parentName}` : 'Chained routine';
      default:
        return 'Manual log anytime';
    }
  };

  return (
    <div className="page-column">
      <div className="top-header">
        <div>
          <h1 className="font-display" style={{ fontSize: 26, fontWeight: 700 }}>
            Routines &amp; Tags
          </h1>
          <p className="muted-text" style={{ margin: '2px 0 0' }}>
            {uiState.routines.length} routines • {uiState.tags.length} tags
          </p>
        </div>
        <ActiveProfileChip
          activeProfile={uiState.activeProfile}
          onClick={onOpenProfileManager}
        />
      </div>

      <div className="segmented-bar" role="tablist">
        <button
          type="button"
          role="tab"
          aria-selected={tab === 'ROUTINES'}
          className={`segmented-btn ${tab === 'ROUTINES' ? 'active' : ''}`}
          onClick={() => setTab('ROUTINES')}
        >
          Routines ({uiState.routines.length})
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={tab === 'TAGS'}
          className={`segmented-btn ${tab === 'TAGS' ? 'active' : ''}`}
          onClick={() => setTab('TAGS')}
        >
          Tags ({uiState.tags.length})
        </button>
      </div>

      {tab === 'ROUTINES' ? (
        <div className="col-gap-12">
          <div style={{ position: 'relative' }}>
            <Search
              size={17}
              color="var(--on-surface-variant)"
              style={{ position: 'absolute', left: 13, top: '50%', transform: 'translateY(-50%)' }}
            />
            <input
              type="search"
              className="input-control"
              style={{ paddingLeft: 38 }}
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              placeholder="Search routines, notes, or tags..."
              aria-label="Search routines"
            />
          </div>

          {filteredRoutines.length === 0 ? (
            <div className="section-card col-gap-12" style={{ padding: 20, alignItems: 'center' }}>
              <p className="muted-text" style={{ margin: 0 }}>
                No routines found.
              </p>
              <button
                type="button"
                className="btn btn-primary"
                onClick={() => onOpenRoutineEditor(null)}
              >
                <Plus size={17} />
                Create Routine
              </button>
            </div>
          ) : (
            filteredRoutines.map((item) => {
              const { routine, tags, dependsOnRoutine } = item;
              const hex = argbToCssHex(routine.colorArgb);
              return (
                <div key={routine.id} className="card" style={{ padding: 14 }}>
                  <div className="row-between" style={{ alignItems: 'flex-start' }}>
                    <div
                      role="button"
                      tabIndex={0}
                      onClick={() => onOpenRoutineDetail(routine.id)}
                      onKeyDown={(e) => {
                        if (e.key === 'Enter' || e.key === ' ') {
                          e.preventDefault();
                          onOpenRoutineDetail(routine.id);
                        }
                      }}
                      className="row-gap-12"
                      style={{ flex: 1, cursor: 'pointer', minWidth: 0 }}
                    >
                      <span
                        style={{
                          width: 42,
                          height: 42,
                          borderRadius: 'var(--r-sm)',
                          background: argbWithAlpha(routine.colorArgb, 0.16),
                          color: hex,
                          display: 'inline-flex',
                          alignItems: 'center',
                          justifyContent: 'center',
                          flexShrink: 0,
                        }}
                      >
                        <RoutineIcon iconKey={routine.iconKey} size={20} />
                      </span>
                      <div style={{ minWidth: 0 }}>
                        <div style={{ fontWeight: 700, fontSize: 15 }}>{routine.name}</div>
                        <div className="muted-text" style={{ fontSize: 12 }}>
                          {ruleLabel(
                            routine.ruleType,
                            routine.intervalMinutes,
                            dependsOnRoutine?.name,
                          )}
                        </div>
                      </div>
                    </div>

                    <div className="row-gap-8">
                      <button
                        type="button"
                        className="icon-btn"
                        onClick={() => onOpenRoutineEditor(routine.id)}
                        aria-label={`Edit ${routine.name}`}
                      >
                        <Edit3 size={17} />
                      </button>
                      <button
                        type="button"
                        role="switch"
                        aria-checked={routine.isActive}
                        aria-label={`Toggle ${routine.name} active`}
                        className={`switch-toggle ${routine.isActive ? 'on' : ''}`}
                        onClick={() => actions.toggleRoutineActive(routine.id, !routine.isActive)}
                      >
                        <span className="switch-thumb" />
                      </button>
                    </div>
                  </div>

                  {tags.length > 0 && (
                    <div className="wrap-row" style={{ marginTop: 10 }}>
                      {tags.map((tag) => (
                        <TagChipPill
                          key={tag.id}
                          tag={tag}
                          onClick={() => onOpenTagDetail(tag.id)}
                        />
                      ))}
                    </div>
                  )}
                </div>
              );
            })
          )}
        </div>
      ) : (
        <div className="col-gap-12">
          <div className="row-between">
            <span className="muted-text">
              Group routines cleanly and view cross-routine tag summaries
            </span>
            <button
              type="button"
              className="btn btn-sm btn-primary"
              onClick={() => setCreatingTag(true)}
            >
              <TagIcon size={15} />
              New Tag
            </button>
          </div>

          {uiState.tagsWithStats.length === 0 ? (
            <div className="section-card" style={{ padding: 20, textAlign: 'center' }}>
              <p className="muted-text" style={{ margin: 0 }}>
                No tags in this profile yet.
              </p>
            </div>
          ) : (
            uiState.tagsWithStats.map((stat) => {
              const hex = argbToCssHex(stat.tag.colorArgb);
              return (
                <div key={stat.tag.id} className="card" style={{ padding: 14 }}>
                  <div className="row-between">
                    <div
                      role="button"
                      tabIndex={0}
                      onClick={() => onOpenTagDetail(stat.tag.id)}
                      onKeyDown={(e) => {
                        if (e.key === 'Enter' || e.key === ' ') {
                          e.preventDefault();
                          onOpenTagDetail(stat.tag.id);
                        }
                      }}
                      className="row-gap-12"
                      style={{ flex: 1, cursor: 'pointer', minWidth: 0 }}
                    >
                      <span
                        style={{
                          width: 40,
                          height: 40,
                          borderRadius: 'var(--r-sm)',
                          background: argbWithAlpha(stat.tag.colorArgb, 0.16),
                          color: hex,
                          display: 'inline-flex',
                          alignItems: 'center',
                          justifyContent: 'center',
                          flexShrink: 0,
                        }}
                      >
                        <RoutineIcon iconKey={stat.tag.iconKey} size={20} />
                      </span>
                      <div>
                        <div style={{ fontWeight: 700, fontSize: 15 }}>#{stat.tag.name}</div>
                        <div className="muted-text" style={{ fontSize: 12 }}>
                          {stat.routineCount} routine{stat.routineCount === 1 ? '' : 's'} •{' '}
                          {stat.todayLogCount} today • {stat.totalLogCount} total
                          {stat.lastLoggedAtMillis != null
                            ? ` • ${formatRelativeAgo(stat.lastLoggedAtMillis, uiState.nowMillis)}`
                            : ''}
                        </div>
                      </div>
                    </div>

                    <div className="row-gap-8">
                      <button
                        type="button"
                        className="icon-btn"
                        onClick={() => setEditingTag(stat.tag)}
                        aria-label={`Edit ${stat.tag.name}`}
                      >
                        <Edit3 size={17} />
                      </button>
                      <button
                        type="button"
                        className="icon-btn"
                        style={{ color: 'var(--error)' }}
                        onClick={() => actions.deleteTag(stat.tag.id)}
                        aria-label={`Delete ${stat.tag.name}`}
                      >
                        <Trash2 size={17} />
                      </button>
                    </div>
                  </div>
                </div>
              );
            })
          )}
        </div>
      )}

      {(creatingTag || editingTag) && (
        <TagEditorDialog
          existing={editingTag}
          onDismiss={() => {
            setCreatingTag(false);
            setEditingTag(null);
          }}
          onSave={(name, colorArgb, iconKey) => {
            actions.saveTag(editingTag?.id ?? null, name, colorArgb, iconKey);
            setCreatingTag(false);
            setEditingTag(null);
          }}
        />
      )}
    </div>
  );
};
