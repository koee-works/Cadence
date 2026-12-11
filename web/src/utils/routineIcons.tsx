import React from 'react';
import {
  AlarmClock,
  Baby,
  Bath,
  BedDouble,
  BellRing,
  Bike,
  BookOpen,
  Briefcase,
  Coffee,
  CupSoda,
  Droplets,
  Dumbbell,
  Footprints,
  Headphones,
  Heart,
  HeartPulse,
  Home,
  Hourglass,
  Laptop,
  Leaf,
  Lightbulb,
  ListChecks,
  Mail,
  Moon,
  Music,
  NotebookPen,
  PawPrint,
  Pill,
  ShoppingCart,
  Smile,
  Sparkles,
  Sprout,
  Star,
  Sun,
  Syringe,
  Tag,
  Thermometer,
  Timer,
  Trees,
  Utensils,
  UtensilsCrossed,
  WashingMachine,
  Waves,
  Zap,
  Clock,
  Activity,
} from 'lucide-react';

export type IconCategory = 'CARE' | 'HEALTH' | 'FITNESS' | 'WORK' | 'HOME' | 'TIME';

export const ICON_CATEGORIES: Array<{ key: IconCategory; label: string }> = [
  { key: 'CARE', label: 'Care' },
  { key: 'HEALTH', label: 'Health' },
  { key: 'FITNESS', label: 'Fitness' },
  { key: 'WORK', label: 'Work' },
  { key: 'HOME', label: 'Home' },
  { key: 'TIME', label: 'Time' },
];

export interface IconChoice {
  key: string;
  label: string;
  category: IconCategory;
}

export const ROUTINE_ICON_CHOICES: IconChoice[] = [
  // Care & Parenting
  { key: 'child_care', label: 'Care', category: 'CARE' },
  { key: 'baby_changing_station', label: 'Diaper', category: 'CARE' },
  { key: 'crib', label: 'Crib / Nap', category: 'CARE' },
  { key: 'stroller', label: 'Stroller', category: 'CARE' },
  { key: 'restaurant', label: 'Feeding', category: 'CARE' },
  { key: 'local_cafe', label: 'Bottle / Drink', category: 'CARE' },
  { key: 'bathtub', label: 'Bath', category: 'CARE' },
  { key: 'water_drop', label: 'Wipe / Water', category: 'CARE' },

  // Health & Wellness
  { key: 'medication', label: 'Meds', category: 'HEALTH' },
  { key: 'vaccines', label: 'Drops / Dose', category: 'HEALTH' },
  { key: 'thermostat', label: 'Temperature', category: 'HEALTH' },
  { key: 'monitor_heart', label: 'Vitals', category: 'HEALTH' },
  { key: 'favorite', label: 'Health', category: 'HEALTH' },
  { key: 'bedtime', label: 'Sleep', category: 'HEALTH' },
  { key: 'spa', label: 'Calm', category: 'HEALTH' },
  { key: 'mood', label: 'Mood', category: 'HEALTH' },

  // Fitness & Outdoors
  { key: 'directions_walk', label: 'Walk', category: 'FITNESS' },
  { key: 'directions_run', label: 'Run', category: 'FITNESS' },
  { key: 'fitness_center', label: 'Workout', category: 'FITNESS' },
  { key: 'directions_bike', label: 'Cycling', category: 'FITNESS' },
  { key: 'pool', label: 'Swim', category: 'FITNESS' },
  { key: 'self_improvement', label: 'Stretch / Focus', category: 'FITNESS' },
  { key: 'park', label: 'Outdoors', category: 'FITNESS' },
  { key: 'wb_sunny', label: 'Daytime', category: 'FITNESS' },

  // Work & Study
  { key: 'laptop_mac', label: 'Work', category: 'WORK' },
  { key: 'menu_book', label: 'Read / Study', category: 'WORK' },
  { key: 'edit_note', label: 'Journal', category: 'WORK' },
  { key: 'lightbulb', label: 'Idea', category: 'WORK' },
  { key: 'headphones', label: 'Audio', category: 'WORK' },
  { key: 'coffee', label: 'Coffee Break', category: 'WORK' },
  { key: 'email', label: 'Inbox', category: 'WORK' },
  { key: 'checklist', label: 'Checklist', category: 'WORK' },

  // Home & Pets
  { key: 'home', label: 'Home', category: 'HOME' },
  { key: 'cleaning_services', label: 'Tidy', category: 'HOME' },
  { key: 'local_laundry_service', label: 'Laundry', category: 'HOME' },
  { key: 'kitchen', label: 'Kitchen', category: 'HOME' },
  { key: 'pets', label: 'Pets', category: 'HOME' },
  { key: 'yard', label: 'Plants', category: 'HOME' },
  { key: 'shopping_cart', label: 'Errands', category: 'HOME' },
  { key: 'music_note', label: 'Music', category: 'HOME' },

  // Time & Badges
  { key: 'schedule', label: 'Routine', category: 'TIME' },
  { key: 'timer', label: 'Timer', category: 'TIME' },
  { key: 'alarm', label: 'Alarm', category: 'TIME' },
  { key: 'notifications_active', label: 'Alert', category: 'TIME' },
  { key: 'star', label: 'Milestone', category: 'TIME' },
  { key: 'bolt', label: 'Energy', category: 'TIME' },
  { key: 'eco', label: 'Nature', category: 'TIME' },
  { key: 'label', label: 'Tag', category: 'TIME' },
];

const CHOICE_MAP = new Map(ROUTINE_ICON_CHOICES.map((c) => [c.key, c]));

export function iconLabelFor(key: string): string {
  return CHOICE_MAP.get(key)?.label ?? 'Routine';
}

interface RoutineIconProps {
  iconKey: string;
  size?: number;
  className?: string;
  color?: string;
}

export const RoutineIcon: React.FC<RoutineIconProps> = ({
  iconKey,
  size = 20,
  className,
  color,
}) => {
  const props = { size, className, color, strokeWidth: 2, 'aria-hidden': true as const };
  switch (iconKey) {
    case 'child_care':
      return <Baby {...props} />;
    case 'baby_changing_station':
      return <Heart {...props} />;
    case 'crib':
      return <BedDouble {...props} />;
    case 'stroller':
      return <Footprints {...props} />;
    case 'restaurant':
      return <Utensils {...props} />;
    case 'local_cafe':
      return <CupSoda {...props} />;
    case 'bathtub':
      return <Bath {...props} />;
    case 'water_drop':
      return <Droplets {...props} />;
    case 'medication':
      return <Pill {...props} />;
    case 'vaccines':
      return <Syringe {...props} />;
    case 'thermostat':
      return <Thermometer {...props} />;
    case 'monitor_heart':
      return <HeartPulse {...props} />;
    case 'favorite':
      return <Heart {...props} />;
    case 'bedtime':
      return <Moon {...props} />;
    case 'spa':
      return <Sparkles {...props} />;
    case 'mood':
      return <Smile {...props} />;
    case 'directions_walk':
      return <Footprints {...props} />;
    case 'directions_run':
      return <Activity {...props} />;
    case 'fitness_center':
      return <Dumbbell {...props} />;
    case 'directions_bike':
      return <Bike {...props} />;
    case 'pool':
      return <Waves {...props} />;
    case 'self_improvement':
      return <Briefcase {...props} />;
    case 'park':
      return <Trees {...props} />;
    case 'wb_sunny':
      return <Sun {...props} />;
    case 'laptop_mac':
      return <Laptop {...props} />;
    case 'menu_book':
      return <BookOpen {...props} />;
    case 'edit_note':
      return <NotebookPen {...props} />;
    case 'lightbulb':
      return <Lightbulb {...props} />;
    case 'headphones':
      return <Headphones {...props} />;
    case 'coffee':
      return <Coffee {...props} />;
    case 'email':
      return <Mail {...props} />;
    case 'checklist':
      return <ListChecks {...props} />;
    case 'home':
      return <Home {...props} />;
    case 'cleaning_services':
      return <Sparkles {...props} />;
    case 'local_laundry_service':
      return <WashingMachine {...props} />;
    case 'kitchen':
      return <UtensilsCrossed {...props} />;
    case 'pets':
      return <PawPrint {...props} />;
    case 'yard':
      return <Sprout {...props} />;
    case 'shopping_cart':
      return <ShoppingCart {...props} />;
    case 'music_note':
      return <Music {...props} />;
    case 'schedule':
      return <Clock {...props} />;
    case 'timer':
      return <Timer {...props} />;
    case 'alarm':
      return <AlarmClock {...props} />;
    case 'notifications_active':
      return <BellRing {...props} />;
    case 'star':
      return <Star {...props} />;
    case 'bolt':
      return <Zap {...props} />;
    case 'eco':
      return <Leaf {...props} />;
    case 'label':
      return <Tag {...props} />;
    default:
      return <Hourglass {...props} />;
  }
};
