import * as React from 'react'
import * as TabsPrimitive from '@radix-ui/react-tabs'
import { cn } from '@/lib/utils'

function Tabs({
  className,
  ...props
}: React.ComponentProps<typeof TabsPrimitive.Root>) {
  return (
    <TabsPrimitive.Root
      data-slot='tabs'
      className={cn('flex flex-col gap-2', className)}
      {...props}
    />
  )
}

/** pill 用于卡片内切换；page 用于整页的页签，选中态与底部导航同一种胶囊。 */
function TabsList({
  className,
  variant = 'pill',
  ...props
}: React.ComponentProps<typeof TabsPrimitive.List> & { variant?: 'pill' | 'page' }) {
  return (
    <TabsPrimitive.List
      data-slot='tabs-list'
      data-variant={variant}
      className={cn(
        'group/tabs-list text-muted-foreground',
        variant === 'page'
          ? 'no-scrollbar flex w-full items-center gap-1 overflow-x-auto'
          : 'inline-flex h-auto w-fit flex-wrap items-center justify-start gap-1 rounded-full bg-secondary p-1',
        className
      )}
      {...props}
    />
  )
}

function TabsTrigger({
  className,
  ...props
}: React.ComponentProps<typeof TabsPrimitive.Trigger>) {
  return (
    <TabsPrimitive.Trigger
      data-slot='tabs-trigger'
      className={cn(
        "tap-target inline-flex h-8 flex-none items-center justify-center gap-1.5 rounded-full border-0 px-3 py-1 text-[13px] font-medium whitespace-nowrap text-muted-foreground transition-colors outline-none focus-visible:ring-2 focus-visible:ring-ring/50 disabled:pointer-events-none disabled:opacity-50 data-[state=active]:bg-card data-[state=active]:text-foreground data-[state=active]:shadow-xs [&_svg]:pointer-events-none [&_svg]:shrink-0 [&_svg:not([class*='size-'])]:size-4",
        'group-data-[variant=page]/tabs-list:h-10 group-data-[variant=page]/tabs-list:px-4 group-data-[variant=page]/tabs-list:text-[15px] group-data-[variant=page]/tabs-list:hover:text-foreground group-data-[variant=page]/tabs-list:data-[state=active]:bg-primary-soft group-data-[variant=page]/tabs-list:data-[state=active]:text-primary-soft-foreground group-data-[variant=page]/tabs-list:data-[state=active]:shadow-none',
        className
      )}
      {...props}
    />
  )
}

function TabsContent({
  className,
  ...props
}: React.ComponentProps<typeof TabsPrimitive.Content>) {
  return (
    <TabsPrimitive.Content
      data-slot='tabs-content'
      className={cn('flex-1 outline-none', className)}
      {...props}
    />
  )
}

export { Tabs, TabsList, TabsTrigger, TabsContent }
