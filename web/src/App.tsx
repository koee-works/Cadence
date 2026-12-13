import React, { useCallback, useEffect, useState } from 'react';
import {
  Calendar,
  Clock,
  Home,
  ListChecks,
  Plus,
  Settings,
  X,
} from 'lucide-react';
import { ProfileManagerModal } from './components/ProfileComponents';
import { CadenceProvider, useCadenceStore } from './store/useCadenceStore';
import { DailySummaryScreen } from './screens/DailySummaryScreen';
import { DashboardScreen } from './screens/DashboardScreen';
import { OnboardingScreen } from './screens/OnboardingScreen';
import { RoutineDetailScreen } from './screens/RoutineDetailScreen';
import { RoutineEditorScreen } from './screens/RoutineEditorScreen';
import { RoutinesAndTagsScreen } from './screens/RoutinesAndTagsScreen';
import { SettingsScreen } from './screens/SettingsScreen';
import { TagDetailScreen } from './screens/TagDetailScreen';

type TopTab = 'dashboard' | 'routines' | 'summary' | 'settings';

type SubRoute =
  | { type: 'routine_detail'; id: number }
  | { type: 'tag_detail'; id: number }
  | { type: 'routine_editor'; id: number | null };

const NAV_ITEMS: Array<{
  key: TopTab;
  label: string;
  icon: React.ReactNode;
}> = [
  { key: 'dashboard', label: 'Today', icon: <Home size={20} /> },
  { key: 'routines', label: 'Routines', icon: <ListChecks size={20} /> },
  { key: 'summary', label: 'Summary', icon: <Calendar size={20} /> },
  { key: 'settings', label: 'Settings', icon: <Settings size={20} /> },
];

const CadenceShell: React.FC<{
  pendingRoutineId: number | null;
  onClearPendingRoutine: () => void;
}> = ({ pendingRoutineId, onClearPendingRoutine }) => {
  const { uiState, actions } = useCadenceStore();
  const [tab, setTab] = useState<TopTab>('dashboard');
  const [subRouteStack, setSubRouteStack] = useState<SubRoute[]>([]);
  const [showProfileManager, setShowProfileManager] = useState(false);

  const currentSubRoute =
    subRouteStack.length > 0 ? subRouteStack[subRouteStack.length - 1] : null;

  const pushSubRoute = useCallback((route: SubRoute) => {
    setSubRouteStack((prev) => [...prev, route]);
    if (typeof window !== 'undefined' && window.history?.pushState) {
      window.history.pushState({ cadenceSub: true }, '');
    }
  }, []);

  const popSubRoute = useCallback(() => {
    setSubRouteStack((prev) => (prev.length > 0 ? prev.slice(0, -1) : prev));
  }, []);

  useEffect(() => {
    const onPopState = () => {
      setSubRouteStack((prev) => (prev.length > 0 ? prev.slice(0, -1) : prev));
    };
    window.addEventListener('popstate', onPopState);
    return () => window.removeEventListener('popstate', onPopState);
  }, []);

  useEffect(() => {
    if (pendingRoutineId != null) {
      pushSubRoute({ type: 'routine_detail', id: pendingRoutineId });
      onClearPendingRoutine();
    }
  }, [pendingRoutineId, onClearPendingRoutine, pushSubRoute]);

  const selectTab = (nextTab: TopTab) => {
    setTab(nextTab);
    setSubRouteStack([]);
  };

  if (!uiState.settings.hasCompletedOnboarding) {
    return (
      <div className="app-shell">
        <OnboardingScreen onComplete={actions.completeOnboarding} />
        {uiState.bannerMessage && (
          <SnackbarToast message={uiState.bannerMessage} onDismiss={actions.dismissBanner} />
        )}
      </div>
    );
  }

  const showFab =
    currentSubRoute == null && (tab === 'dashboard' || tab === 'routines');

  return (
    <div className="app-shell">
      <div className="app-body-row">
        {/* Desktop / Tablet Navigation Rail */}
        <aside className="nav-rail" aria-label="Primary navigation">
          <div className="nav-rail-brand" title="Cadence">
            <Clock size={22} />
          </div>
          {NAV_ITEMS.map((item) => {
            const active = currentSubRoute == null && tab === item.key;
            return (
              <button
                key={item.key}
                type="button"
                className={`nav-item-btn ${active ? 'active' : ''}`}
                onClick={() => selectTab(item.key)}
                aria-current={active ? 'page' : undefined}
              >
                <span className="nav-pill">{item.icon}</span>
                <span>{item.label}</span>
              </button>
            );
          })}
        </aside>

        {/* Main Content */}
        <main className="main-scroll">
          {currentSubRoute?.type === 'routine_detail' ? (
            <RoutineDetailScreen
              routineId={currentSubRoute.id}
              onBack={popSubRoute}
              onEditRoutine={(id) => pushSubRoute({ type: 'routine_editor', id })}
              onOpenRoutineDetail={(id) => pushSubRoute({ type: 'routine_detail', id })}
              onOpenTagDetail={(id) => pushSubRoute({ type: 'tag_detail', id })}
            />
          ) : currentSubRoute?.type === 'tag_detail' ? (
            <TagDetailScreen
              tagId={currentSubRoute.id}
              onBack={popSubRoute}
              onOpenRoutineDetail={(id) => pushSubRoute({ type: 'routine_detail', id })}
            />
          ) : currentSubRoute?.type === 'routine_editor' ? (
            <RoutineEditorScreen
              routineId={currentSubRoute.id}
              onBack={popSubRoute}
            />
          ) : tab === 'dashboard' ? (
            <DashboardScreen
              onSelectProfile={actions.switchProfile}
              onOpenProfileManager={() => setShowProfileManager(true)}
              onOpenRoutineDetail={(id) => pushSubRoute({ type: 'routine_detail', id })}
              onOpenTagDetail={(id) => pushSubRoute({ type: 'tag_detail', id })}
              onOpenRoutineEditor={() => pushSubRoute({ type: 'routine_editor', id: null })}
              onOpenSummaryTab={() => selectTab('summary')}
            />
          ) : tab === 'routines' ? (
            <RoutinesAndTagsScreen
              onOpenProfileManager={() => setShowProfileManager(true)}
              onOpenRoutineDetail={(id) => pushSubRoute({ type: 'routine_detail', id })}
              onOpenRoutineEditor={(id) => pushSubRoute({ type: 'routine_editor', id })}
              onOpenTagDetail={(id) => pushSubRoute({ type: 'tag_detail', id })}
            />
          ) : tab === 'summary' ? (
            <DailySummaryScreen
              onOpenProfileManager={() => setShowProfileManager(true)}
              onOpenRoutineDetail={(id) => pushSubRoute({ type: 'routine_detail', id })}
              onOpenTagDetail={(id) => pushSubRoute({ type: 'tag_detail', id })}
            />
          ) : (
            <SettingsScreen onOpenProfileManager={() => setShowProfileManager(true)} />
          )}
        </main>
      </div>

      {/* Extended FAB */}
      {showFab && (
        <button
          type="button"
          className="fab-extended"
          onClick={() => pushSubRoute({ type: 'routine_editor', id: null })}
        >
          <Plus size={20} />
          Add Routine
        </button>
      )}

      {/* Mobile Bottom Navigation */}
      <nav className="bottom-nav" aria-label="Primary navigation">
        {NAV_ITEMS.map((item) => {
          const active = currentSubRoute == null && tab === item.key;
          return (
            <button
              key={item.key}
              type="button"
              className={`nav-item-btn ${active ? 'active' : ''}`}
              onClick={() => selectTab(item.key)}
              aria-current={active ? 'page' : undefined}
            >
              <span className="nav-pill">{item.icon}</span>
              <span>{item.label}</span>
            </button>
          );
        })}
      </nav>

      {showProfileManager && (
        <ProfileManagerModal
          profiles={uiState.profiles}
          activeProfileId={uiState.activeProfile?.id ?? null}
          isGoogleSignedIn={uiState.isGoogleSignedIn}
          currentUserUid={uiState.currentUserUid}
          onDismiss={() => setShowProfileManager(false)}
          onSelectProfile={actions.switchProfile}
          onCreateProfile={actions.createProfile}
          onUpdateProfile={actions.updateProfile}
          onDeleteProfile={actions.deleteProfile}
          onEnableProfileSharing={actions.enableProfileSharing}
          onJoinSharedProfile={actions.joinSharedProfile}
          onLeaveSharedProfile={actions.leaveSharedProfile}
          onBanner={actions.showBanner}
        />
      )}

      {uiState.bannerMessage && (
        <SnackbarToast message={uiState.bannerMessage} onDismiss={actions.dismissBanner} />
      )}
    </div>
  );
};

const SnackbarToast: React.FC<{ message: string; onDismiss: () => void }> = ({
  message,
  onDismiss,
}) => (
  <div className="snackbar-toast" role="status" aria-live="polite">
    <span style={{ flex: 1 }}>{message}</span>
    <button
      type="button"
      onClick={onDismiss}
      aria-label="Dismiss message"
      style={{
        border: 'none',
        background: 'transparent',
        color: 'inherit',
        display: 'inline-flex',
        padding: 4,
      }}
    >
      <X size={16} />
    </button>
  </div>
);

export const App: React.FC = () => {
  const [pendingRoutineId, setPendingRoutineId] = useState<number | null>(null);
  const handleClear = useCallback(() => setPendingRoutineId(null), []);

  return (
    <CadenceProvider onNavigateToRoutine={(id) => setPendingRoutineId(id)}>
      <CadenceShell
        pendingRoutineId={pendingRoutineId}
        onClearPendingRoutine={handleClear}
      />
    </CadenceProvider>
  );
};

export default App;
