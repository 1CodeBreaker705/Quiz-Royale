export const ui = {
  page: 'mx-auto w-full max-w-[1220px] flex-1 px-4 pt-7 pb-14 sm:px-6',
  pageNarrow: 'mx-auto w-full max-w-[820px] flex-1 px-4 pt-7 pb-14 sm:px-6',
  card: 'rounded-xl border border-[#e5dced] bg-white p-5 shadow-[0_1px_2px_rgba(24,19,29,0.05)] dark:border-[#2e253e] dark:bg-[#171320] dark:shadow-[0_1px_2px_rgba(0,0,0,0.34)]',
  cardHeader: 'mb-4 flex items-center justify-between gap-3',
  cardTitle: 'm-0 flex items-center gap-2 text-base font-bold tracking-tight',
  pageHeader: 'mb-6 flex flex-wrap items-end justify-between gap-4',
  pageTitle: 'm-0 text-2xl font-extrabold tracking-tight leading-tight',
  pageSubtitle: 'mt-1 mb-0 text-sm text-[#5d5368] dark:text-[#afa4be]',
  label: 'text-[12.5px] font-semibold text-[#5d5368] dark:text-[#afa4be]',
  input:
    'w-full rounded-lg border border-[#e5dced] bg-[#faf7fb] px-3 py-2.25 text-sm text-inherit outline-none transition focus:border-[#db2777] focus:ring-3 focus:ring-[#fce7f3] dark:border-[#2e253e] dark:bg-[#0f0c14] dark:focus:border-[#ec4899] dark:focus:ring-pink-500/20',
  btnBase:
    'inline-flex h-[38px] items-center justify-center gap-1.5 whitespace-nowrap rounded-lg border px-3.5 text-[13.5px] font-semibold transition-[transform,box-shadow,border-color,background-color] duration-100 active:translate-y-px disabled:cursor-not-allowed disabled:opacity-50 cursor-pointer',
  btnSm: 'h-8 px-2.5 text-[12.5px]',
  btnPrimary:
    'border-transparent bg-gradient-to-r from-[#7c3aed] via-[#db2777] to-[#e11d48] text-white shadow-xs hover:from-[#6d28d9] hover:via-[#be185d] hover:to-[#be123c] dark:from-[#8b5cf6] dark:via-[#ec4899] dark:to-[#f43f5e] dark:hover:from-[#7c3aed] dark:hover:via-[#db2777] dark:hover:to-[#e11d48]',
  btnSecondary:
    'border-[#e5dced] bg-[#f3edf6] text-[#18131d] hover:border-[#cfc0dc] hover:bg-[#f9f6fb] dark:border-[#2e253e] dark:bg-[#211b2d] dark:text-[#f5f2f8] dark:hover:border-[#43375a] dark:hover:bg-[#282137]',
  btnDanger:
    'border-[#fecaca] bg-[#fef2f2] text-[#b91c1c] hover:brightness-95 dark:border-red-400/35 dark:bg-red-500/15 dark:text-red-400',
  btnGhost:
    'border-transparent bg-transparent px-2.5 text-[#5d5368] hover:bg-[#f3edf6] hover:text-[#18131d] dark:text-[#afa4be] dark:hover:bg-[#211b2d] dark:hover:text-[#f5f2f8]',
  btnIcon:
    'inline-grid h-[34px] w-[34px] shrink-0 place-items-center rounded-lg border border-[#e5dced] bg-white text-[#3b3245] transition-[border-color,background-color] duration-100 hover:bg-[#f3edf6] hover:text-[#18131d] dark:border-[#2e253e] dark:bg-[#171320] dark:text-[#dfd6eb] dark:hover:bg-[#211b2d] dark:hover:text-[#f5f2f8] cursor-pointer',
  rosterRow:
    'flex items-center justify-between gap-2.5 rounded-[9px] border border-[#e5dced] bg-[#faf7fb] px-3 py-2.5 dark:border-[#2e253e] dark:bg-[#0f0c14]',
  badgeBase:
    'inline-flex items-center gap-1 rounded-md border px-2 py-0.5 text-[11.5px] font-bold tracking-[0.02em]',
  badgeNeutral:
    'border-[#e5dced] bg-[#f3edf6] text-[#5d5368] dark:border-[#2e253e] dark:bg-[#211b2d] dark:text-[#afa4be]',
  badgeAccent:
    'border-[#f5b8d9] bg-gradient-to-r from-[#f5f3ff] via-[#fdf2f8] to-[#fff1f2] text-[#9d174d] dark:border-pink-500/35 dark:from-purple-500/15 dark:via-pink-500/15 dark:to-rose-500/15 dark:text-pink-300',
  badgeSuccess:
    'border-[#a7f3d0] bg-[#ecfdf5] text-[#047857] dark:border-emerald-400/35 dark:bg-emerald-500/15 dark:text-emerald-400',
  badgeWarn:
    'border-[#fde68a] bg-[#fffbeb] text-[#a16207] dark:border-amber-400/35 dark:bg-amber-500/15 dark:text-amber-300',
  badgeDanger:
    'border-[#fecaca] bg-[#fef2f2] text-[#b91c1c] dark:border-red-400/35 dark:bg-red-500/15 dark:text-red-400',
  alertBase:
    'flex items-start justify-between gap-2.5 rounded-[9px] border px-3.5 py-2.5 text-[13.5px]',
  accentIcon: 'text-[#db2777] dark:text-pink-400',
  accentText: 'text-[#be185d] dark:text-pink-400',
  accentGradient:
    'bg-gradient-to-r from-[#7c3aed] via-[#db2777] to-[#e11d48] dark:from-[#8b5cf6] dark:via-[#ec4899] dark:to-[#f43f5e]',
  optionIdle:
    'border-[#e5dced] bg-[#faf7fb] hover:border-[#cfc0dc] hover:bg-[#f6f1f9] dark:border-[#2e253e] dark:bg-[#0f0c14] dark:hover:border-[#43375a] dark:hover:bg-[#1d1729]',
  optionSelected:
    'border-[#db2777] bg-gradient-to-r from-[#f5f3ff] via-[#fdf2f8] to-[#fff1f2] dark:border-[#ec4899] dark:from-purple-500/15 dark:via-pink-500/15 dark:to-rose-500/15',
  keycapIdle: 'border-[#cfc0dc] bg-white dark:border-[#43375a] dark:bg-[#171320]',
  keycapSelected:
    'border-transparent bg-gradient-to-r from-[#7c3aed] via-[#db2777] to-[#e11d48] text-white dark:from-[#8b5cf6] dark:via-[#ec4899] dark:to-[#f43f5e]',
};
