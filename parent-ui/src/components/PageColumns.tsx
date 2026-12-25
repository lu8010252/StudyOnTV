import type { ReactNode } from 'react';

/**
 * 一级页面的版式：宽屏左主右辅两栏，窄屏还原成单列。
 * 窄屏的先后可能和分栏不同（例如待办要排在最前），所以两栏在窄屏下用 contents 拆开，由子块的 order-* 决定顺序。
 */
export default function PageColumns({ main, aside }: { main: ReactNode; aside: ReactNode }) {
  return (
    <div className="grid grid-cols-1 gap-6 pb-6 lg:grid-cols-[minmax(0,1.6fr)_minmax(0,1fr)] lg:items-start lg:gap-6">
      <div className="contents lg:flex lg:min-w-0 lg:flex-col lg:gap-6">{main}</div>
      <div className="contents lg:flex lg:min-w-0 lg:flex-col lg:gap-6">{aside}</div>
    </div>
  );
}
