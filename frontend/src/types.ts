// Mirrors org.icpclive.resolver.plan and org.icpclive.resolver.api.

export interface Problem {
  id: string
  letter: string
  name: string
  color: string | null
}

export interface Team {
  id: string
  displayName: string
  fullName: string
  organization: string | null
  awards: string[]
  qualified: boolean
}

export interface Award {
  id: string
  citation: string
}

export interface Cell {
  attempts: number
  pending: number
  solved: boolean
  firstToSolve: boolean
}

export interface Row {
  solved: number
  penalty: number
  cells: Cell[]
}

export interface Contest {
  name: string
  freezeTimeMinutes: number
  problems: Problem[]
  teams: Team[]
  awards: Award[]
}

export interface Board {
  contest: Contest
  order: string[]
  ranks: number[]
  rows: Record<string, Row>
  totalSteps: number
}

export type Step
  = | { type: 'start', cursor: number }
    | { type: 'focus', team: string, problem: number }
    | {
      type: 'reveal'
      team: string
      problem: number
      accepted: boolean
      row: Row
      from: number
      to: number
      rankPatch: Record<string, number>
      order: string[] | null
      ranks: number[] | null
    }
    | { type: 'award', team: string, awards: string[] }
    | { type: 'cursorUp', cursor: number }
    | { type: 'announce', cursor: number }
    | { type: 'finish' };

export interface CellColors {
  solved: string
  firstToSolve: string
  rejected: string
  pending: string
  notAttempted: string
}

/** Mirrors org.icpclive.resolver.visual.VisualConfig. */
export interface VisualConfig {
  fontFamily: string
  css: string[]
  fontScale: number
  rows: number
  /** How many teams are shown above the team being resolved. */
  cursorRow: number
  headerScale: number
  teamNameScale: number
  resultsScale: number
  teamNameWeight: number
  problemsWeight: number
  background: string
  awardBackground: string | null
  text: string
  mutedText: string
  line: string
  rowStripes: string[]
  currentRow: string
  qualifiedRow: string
  cells: CellColors
  medals: Record<string, string>
  awardTemplate: string | null
}

export interface VisualState {
  config: VisualConfig
  error: string | null
}

/** Which screen a page is, which is also the path of its token endpoint. */
export type Role = 'host' | 'view';

export type LoadingState = 'loading' | 'ready' | 'error';

export interface Status {
  state: LoadingState
  message: string | null
  stale: boolean
}

export type ServerMessage
  = | { type: 'hello', host: boolean }
    | { type: 'visual', visual: VisualState }
    | { type: 'tick' }
    | { type: 'plan', version: number, awardRevision: number, plan: Board }
    | { type: 'steps', version: number, from: number, steps: Step[] }
    | { type: 'position', version: number, index: number, total: number, animate: boolean }
    | { type: 'status', state: LoadingState, message: string | null, stale: boolean, reloadEpoch: number }
    | { type: 'speed', speed: number };

export type NavAction
  = 'next' | 'nextReveal' | 'prev' | 'nextGroup' | 'prevGroup' | 'goto' | 'reset' | 'end';

export type ClientMessage
  = | { type: 'nav', action: NavAction, animate: boolean, index?: number }
    | { type: 'reload' }
    | { type: 'speed', speed: number };
