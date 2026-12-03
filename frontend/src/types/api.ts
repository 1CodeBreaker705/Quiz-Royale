export type UserRole = 'PLAYER' | 'ADMIN';
export type OptionChoice = 'A' | 'B' | 'C' | 'D';
export type Category =
  | 'DSA'
  | 'JAVA'
  | 'PYTHON'
  | 'CPP'
  | 'OOPS'
  | 'DBMS'
  | 'OPERATING_SYSTEMS'
  | 'COMPUTER_NETWORKS'
  | 'SYSTEM_DESIGN';
export type Difficulty = 'EASY' | 'MEDIUM' | 'HARD';
export type PracticeMode = 'UNTIMED' | 'TIMED';

export interface UserResponse {
  id: number;
  username: string;
  email: string;
  role: UserRole;
  createdAt: string;
}

export interface AuthResponse {
  token: string;
  tokenType: string;
  user: UserResponse;
}

export interface CategorySummaryResponse {
  category: Category;
  displayName: string;
  totalQuestions: number;
  easyCount: number;
  mediumCount: number;
  hardCount: number;
}

export interface QuestionResponse {
  id: number;
  questionText: string;
  optionA: string;
  optionB: string;
  optionC: string;
  optionD: string;
  correctOption: OptionChoice;
  explanation: string;
  category: Category;
  categoryDisplayName: string;
  difficulty: Difficulty;
  createdAt: string;
  updatedAt: string;
}

export interface QuestionRequest {
  questionText: string;
  optionA: string;
  optionB: string;
  optionC: string;
  optionD: string;
  correctOption: OptionChoice;
  explanation: string;
  category: Category;
  difficulty: Difficulty;
}

export interface RowIssue {
  rowNumber: number;
  detail: string;
}

export interface CsvImportResponse {
  totalRows: number;
  importedCount: number;
  duplicateCount: number;
  invalidCount: number;
  skippedDuplicates: RowIssue[];
  invalidRows: RowIssue[];
}

export interface PracticeQuestionView {
  questionNumber: number;
  questionId?: number;
  questionText: string;
  optionA: string;
  optionB: string;
  optionC: string;
  optionD: string;
  category: Category;
  categoryDisplayName: string;
  difficulty: Difficulty;
  answered: boolean;
  selectedOption: OptionChoice | null;
  correctOption: OptionChoice | null;
  explanation: string | null;
  correct: boolean | null;
  timedOut: boolean | null;
}

export interface PracticeSessionResponse {
  sessionId: number;
  mode: PracticeMode;
  status: 'IN_PROGRESS' | 'COMPLETED';
  category: Category | null;
  difficulty: Difficulty | null;
  totalQuestions: number;
  currentQuestionIndex: number;
  answeredCount: number;
  score: number;
  accuracyPercentage: number;
  durationSeconds: number | null;
  sessionDeadline: string | null;
  remainingSeconds: number | null;
  currentQuestion: PracticeQuestionView | null;
  questions: PracticeQuestionView[];
  review: PracticeQuestionView[];
}

export interface PracticeAnswerFeedbackResponse {
  sessionId: number;
  questionNumber: number;
  accepted: boolean;
  selectedOption: OptionChoice | null;
  totalQuestions: number;
  hasNextQuestion: boolean;
}

export interface CategoryStatsResponse {
  category: Category;
  displayName: string;
  answeredCount: number;
  correctCount: number;
  accuracyPercentage: number;
}

export interface BattleLeaderboardEntry {
  rank: number;
  username: string;
  score: number;
  correctAnswers: number;
  answeredCount: number;
  currentQuestionNumber: number;
  finished: boolean;
  totalResponseTimeMs: number;
  host: boolean;
  ready: boolean;
  connected: boolean;
}

export interface BattleQuestionView {
  questionNumber: number;
  questionId?: number;
  totalQuestions: number;
  questionText: string;
  optionA: string;
  optionB: string;
  optionC: string;
  optionD: string;
  category: Category;
  categoryDisplayName: string;
  difficulty: Difficulty;
  alreadyAnswered: boolean;
  selectedOption: OptionChoice | null;
}

export interface BattleQuestionReviewView {
  questionNumber: number;
  questionText: string;
  optionA: string;
  optionB: string;
  optionC: string;
  optionD: string;
  category: Category;
  categoryDisplayName: string;
  difficulty: Difficulty;
  correctOption: OptionChoice;
  explanation: string;
  selectedOption: OptionChoice | null;
  answered: boolean;
  correct: boolean;
}

export interface BattleRoomStateResponse {
  roomCode: string;
  status: 'WAITING' | 'IN_PROGRESS' | 'COMPLETED' | 'CANCELLED';
  hostUsername: string;
  category: Category | null;
  difficulty: Difficulty | null;
  questionCount: number;
  durationSeconds: number;
  maxPlayers: number;
  matchDeadline: string | null;
  remainingSeconds: number;
  participants: BattleLeaderboardEntry[];
  currentQuestion: BattleQuestionView | null;
  questions: BattleQuestionView[];
  viewerFinished: boolean;
  review: BattleQuestionReviewView[];
  winnerUsername: string | null;
  createdAt: string;
  startedAt: string | null;
  completedAt: string | null;
}

export type BattleEventType =
  | 'PLAYER_JOINED'
  | 'PLAYER_LEFT'
  | 'PLAYER_DISCONNECTED'
  | 'PLAYER_RECONNECTED'
  | 'READY_CHANGED'
  | 'MATCH_STARTED'
  | 'PROGRESS_UPDATED'
  | 'MATCH_COMPLETED'
  | 'ROOM_CANCELLED';

export interface BattleRoomEvent {
  type: BattleEventType;
  roomCode: string;
  message: string;
  room: BattleRoomStateResponse | null;
  leaderboard: BattleLeaderboardEntry[] | null;
  winnerUsername: string | null;
  timestamp: string;
}

export interface BattleSubmissionAck {
  accepted: boolean;
  questionNumber: number;
  selectedOption: OptionChoice | null;
  reason: string | null;
  timestamp: string;
}

export interface PingResponse {
  username: string;
  reply: string;
  timestamp: string;
}

export interface ApiErrorBody {
  timestamp?: string;
  status: number;
  error?: string;
  message: string;
  errors?: Record<string, string>;
}
