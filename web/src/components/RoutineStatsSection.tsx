import React, { useMemo, useState } from 'react';
import {
  ON_TIME_TOLERANCE_MINUTES,
  RoutineStats,
  STATS_RANGES,
  StatsRange,
  computeRoutineStats,
} from '../engine/routineStats';
import { EventLog, Routine } from '../models/types';
import { formatElapsedMillis, formatMinuteOfDay } from '../utils/timeFormatters';

const WEEKDAYS = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];

const shortDate = (millis: number) =>
  new Date(millis).toLocaleDateString(undefined, { month: 'short', day: 'numeric' });

const Row: React.FC<{ label: string; children: React.ReactNode }> = ({ label, children }) => (
  <div className="row-between" style={{ fontSize: 14, gap: 12, alignItems: 'flex-start' }}>
    <span className="muted-text" style={{ flex: 'none', whiteSpace: 'nowrap' }}>
      {label}
    </span>
    <span style={{ fontWeight: 600, textAlign: 'right', minWidth: 0 }}>{children}</span>
  </div>
);

/** Logs per day (or week) as bars; hover or focus a bar for its count. */
const CountChart: React.FC<{ stats: RoutineStats }> = ({ stats }) => {
  const { buckets, bucketDays } = stats;
  const max = Math.max(1, ...buckets.map((b) => b.count));
  const width = 320;
  const height = 72;
  const gap = 2;
  const barW = Math.max(1, (width - gap * (buckets.length - 1)) / buckets.length);
  const unit = bucketDays === 1 ? 'day' : 'week';
  const [hover, setHover] = useState<number | null>(null);
  const shown = hover != null ? buckets[hover] : null;
  return (
    <div className="col-gap-8">
      <svg
        viewBox={`0 0 ${width} ${height}`}
        width="100%"
        height={height}
        preserveAspectRatio="none"
        role="img"
        aria-label={`Logs per ${unit}: ${buckets.map((b) => `${shortDate(b.startMillis)} ${b.count}`).join(', ')}`}
        onMouseLeave={() => setHover(null)}
      >
        <line x1={0} x2={width} y1={height - 0.5} y2={height - 0.5} stroke="var(--outline-variant)" strokeWidth={1} />
        {buckets.map((b, i) => {
          const h = b.count === 0 ? 0 : Math.max(3, (b.count / max) * (height - 4));
          const x = i * (barW + gap);
          const r = Math.min(4, barW / 2, h);
          // Rounded top, square base on the axis.
          const d = h === 0
            ? ''
            : `M${x},${height} V${height - h + r} Q${x},${height - h} ${x + r},${height - h} H${x + barW - r} Q${x + barW},${height - h} ${x + barW},${height - h + r} V${height} Z`;
          return (
            <g key={b.startMillis} onMouseEnter={() => setHover(i)}>
              {/* Hit area taller than the bar */}
              <rect x={x} y={0} width={barW + gap} height={height} fill="transparent" />
              {d && <path d={d} fill="var(--primary)" opacity={hover == null || hover === i ? 1 : 0.55} />}
            </g>
          );
        })}
      </svg>
      <div className="row-between muted-text" style={{ fontSize: 12 }}>
        <span>{shown ? `${bucketDays === 1 ? shortDate(shown.startMillis) : `Week of ${shortDate(shown.startMillis)}`}: ${shown.count} ${shown.count === 1 ? 'log' : 'logs'}` : shortDate(stats.rangeStartMillis)}</span>
        <span>{shown ? '' : 'Today'}</span>
      </div>
    </div>
  );
};

/** Weekday × hour counts, one hue light→dark. A CSS grid, so it fits any width. */
const HeatMap: React.FC<{ heatmap: number[][]; use24Hour: boolean }> = ({ heatmap, use24Hour }) => {
  const max = Math.max(1, ...heatmap.flat());
  const [hover, setHover] = useState<[number, number] | null>(null);
  const busiest = heatmap
    .flatMap((row, d) => row.map((n, h) => ({ d, h, n })))
    .sort((a, b) => b.n - a.n)[0];
  const busiestText =
    busiest && busiest.n > 0
      ? `Busiest: ${WEEKDAYS[busiest.d]} around ${formatMinuteOfDay(busiest.h * 60, use24Hour)}`
      : 'No logs in this period';
  return (
    <div className="col-gap-8">
      <div
        role="img"
        aria-label={busiestText}
        onMouseLeave={() => setHover(null)}
        style={{ display: 'grid', gridTemplateColumns: '36px repeat(24, minmax(0, 1fr))', gap: 2, alignItems: 'center' }}
      >
        {heatmap.map((row, d) => (
          <React.Fragment key={d}>
            <span className="muted-text" style={{ fontSize: 12, lineHeight: 1 }}>
              {WEEKDAYS[d]}
            </span>
            {row.map((n, h) => (
              <span
                key={h}
                onMouseEnter={() => setHover([d, h])}
                style={{
                  aspectRatio: '1',
                  maxHeight: 16,
                  borderRadius: 2,
                  background: n === 0 ? 'var(--surface-low)' : 'var(--primary)',
                  opacity: n === 0 ? 1 : 0.25 + 0.75 * (n / max),
                  outline: hover && hover[0] === d && hover[1] === h ? '1px solid var(--on-surface)' : 'none',
                }}
              />
            ))}
          </React.Fragment>
        ))}
        <span />
        {[0, 6, 12, 18].map((h) => (
          <span
            key={h}
            className="muted-text"
            style={{ gridColumn: `${h + 2} / span 6`, fontSize: 12, whiteSpace: 'nowrap', marginTop: 4 }}
          >
            {formatMinuteOfDay(h * 60, use24Hour)}
          </span>
        ))}
      </div>
      <span className="muted-text" style={{ fontSize: 12 }}>
        {hover
          ? `${WEEKDAYS[hover[0]]}, ${formatMinuteOfDay(hover[1] * 60, use24Hour)}: ${heatmap[hover[0]][hover[1]]} ${heatmap[hover[0]][hover[1]] === 1 ? 'log' : 'logs'}`
          : busiestText}
      </span>
    </div>
  );
};

export const RoutineStatsSection: React.FC<{
  routine: Routine;
  logs: EventLog[];
  parentLogs: EventLog[];
  shared: boolean;
  nowMillis: number;
  use24Hour: boolean;
  onLogNow: () => void;
}> = ({ routine, logs, parentLogs, shared, nowMillis, use24Hour, onLogNow }) => {
  const [range, setRange] = useState<StatsRange>(30);
  // Recompute when logs or settings change, or once a minute, not on every clock tick.
  const minute = Math.floor(nowMillis / 60_000);
  const stats = useMemo(
    () =>
      computeRoutineStats({
        routine,
        logs,
        parentLogMillis: parentLogs.map((l) => l.loggedAtMillis),
        shared,
        range,
        nowMillis: minute * 60_000,
      }),
    [routine, logs, parentLogs, shared, range, minute],
  );

  if (logs.length === 0) {
    return (
      <div className="card col-gap-12" style={{ padding: 16 }}>
        <h3 className="font-display" style={{ fontSize: 16 }}>
          No stats yet
        </h3>
        <p className="muted-text" style={{ margin: 0, fontSize: 14 }}>
          Log this routine and its streaks, timing and busiest hours show up here.
        </p>
        <div>
          <button type="button" className="btn btn-primary btn-sm choice-chip" onClick={onLogNow}>
            Log Now
          </button>
        </div>
      </div>
    );
  }

  return (
    <div className="card col-gap-12" style={{ padding: 16 }}>
      <div className="row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
        <h3 className="font-display" style={{ fontSize: 16 }}>
          Stats
        </h3>
        <div className="wrap-row" role="group" aria-label="Period">
          {STATS_RANGES.map(([value, label]) => {
            const selected = range === value;
            return (
              <button
                key={label}
                type="button"
                className="btn btn-sm choice-chip"
                aria-pressed={selected}
                onClick={() => setRange(value)}
                style={{
                  background: selected ? 'var(--primary-container)' : 'var(--surface-low)',
                  color: selected ? 'var(--on-primary-container)' : 'var(--on-surface)',
                  borderColor: selected ? 'var(--primary)' : 'var(--card-border)',
                }}
              >
                {label}
              </button>
            );
          })}
        </div>
      </div>

      <Row label="Logs">
        {stats.totalLogs}
        {stats.trendPercent != null && (
          <span className="muted-text" style={{ fontWeight: 600 }}>
            {' '}
            · {stats.trendPercent >= 0 ? '↑' : '↓'} {Math.abs(stats.trendPercent)}% vs previous
          </span>
        )}
      </Row>
      <CountChart stats={stats} />

      <Row label="Streak">
        {stats.streak.current} {stats.streak.current === 1 ? 'day' : 'days'}
        <span className="muted-text" style={{ fontWeight: 600 }}> · best {stats.streak.best}</span>
      </Row>

      {stats.gaps && (
        <Row label="Time between logs">
          Typically {formatElapsedMillis(stats.gaps.medianMillis)}
          <div className="muted-text" style={{ fontWeight: 600, fontSize: 12 }}>
            Middle half {formatElapsedMillis(stats.gaps.p25Millis)}–{formatElapsedMillis(stats.gaps.p75Millis)} · range{' '}
            {formatElapsedMillis(stats.gaps.minMillis)}–{formatElapsedMillis(stats.gaps.maxMillis)}
          </div>
        </Row>
      )}

      {stats.onTime && (
        <Row label="On time">
          {stats.onTime.percent}%
          <div className="muted-text" style={{ fontWeight: 600, fontSize: 12 }}>
            {stats.onTime.onTime} of {stats.onTime.eligible} within {ON_TIME_TOLERANCE_MINUTES}m of due
            {stats.onTime.medianLateMinutes != null && ` · typically ${stats.onTime.medianLateMinutes}m late otherwise`}
          </div>
        </Row>
      )}

      {stats.missed && (
        <Row label="Missed slots">
          {stats.missed.missed} of {stats.missed.slots} ({stats.missed.percent}%)
          {stats.missed.worst.length > 0 && (
            <div className="muted-text" style={{ fontWeight: 600, fontSize: 12 }}>
              Most missed:{' '}
              {stats.missed.worst
                .map((w) => `${formatMinuteOfDay(w.minuteOfDay, use24Hour)} ${w.weekend ? 'weekends' : 'weekdays'}`)
                .join(', ')}
            </div>
          )}
        </Row>
      )}

      {stats.byMember && stats.byMember.length > 0 && (
        <Row label="Who logged">{stats.byMember.map((m) => `${m.name} ${m.count}`).join(' · ')}</Row>
      )}

      <div className="col-gap-8">
        <span className="muted-text" style={{ fontSize: 14, fontWeight: 600 }}>
          Time of day
        </span>
        <HeatMap heatmap={stats.heatmap} use24Hour={use24Hour} />
      </div>
    </div>
  );
};
