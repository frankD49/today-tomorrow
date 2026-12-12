# TODAY — Android MMP

TODAY offers a daily planner and a separate Time Manager month planner, built with Kotlin, Jetpack Compose, Room, and DataStore. Daily itineraries reset each day. Yesterday's automatically calculated completion score can appear in the next daily plan. Weekly goals and assessments persist independently.

## Plan today

At the chosen local morning time, send **Plan today**. Opening the app always offers that same action when today's plan has not been started. Users can type or dictate an itinerary into a draft and manually create timed blocks. Each block has a name, start time, duration, and fixed/flexible designation. Fixed appointments retain their time; flexible activities can move into a suitable slot remaining today.

Show **Yesterday’s completion · N%** above itinerary entry only if the closure record is dated yesterday and its percentage is non-null. Zero is valid. Ask **Let's make every second count for you!**

Daily itineraries have no history, date navigation, future entry, or carryover. Time Manager provides month navigation and persistent weekly goals.

## Follow and adjust today

Show Now, Next, a countdown, and transition notifications. Completing, leaving unfinished, or rescheduling an activity always validates its plan ID and local date. Replanning finds the first unoccupied interval remaining today, preserving other planned blocks including fixed appointments. If none fits, show **No free slot left today** and offer **Leave unfinished**. Retain unfinished and unconfirmed blocks in today's overview until closure.

## Today's overview

Before closing, show completed, unfinished, and unconfirmed activities. Future scheduled activities are shown too. Show **Completion score**: completed activities divided by all activities, multiplied by 100 and rounded to the nearest whole percent. Unfinished, unconfirmed, and future activities count as incomplete. An empty plan has no score.

Offer **Save and close today**. Recalculate the score from stored blocks inside the closure transaction, atomically write the dated nullable percentage, and delete the daily plan and blocks. Then cancel its alarms and dismiss notifications. Show **Today is closed** on the same local date, including after process restart.

On local-date rollover, delete any expired draft or active plan without synthesizing an assessment. A new day is blank. Keep at most one closure record; replace it on close, and expire it when older than yesterday. Preferences persist independently.

## Time Manager

- A persistent mode switch selects Today or Time Manager.
- Months are divided into Monday–Sunday weeks, clipped at month boundaries; each date belongs to exactly one displayed week in its month.
- Each weekly goal contains a title, positive numerical target, unit, and non-negative achieved amount. Non-finite values are rejected. One-off goals use target 1.
- Users can add, edit, and delete goals, record progress, and assess a week. Weekly attainment is the equally weighted average of per-goal achievement/target ratios capped at 100%. No goals means no assessment.
- Assessments store a score and timestamp. Any goal change atomically invalidates its week's assessment. Weekly data survives daily closure, rollover, mode changes, and process restarts.
- Monthly goals are not automatically linked to daily activity completion; users explicitly record weekly achievements.

## Storage and lifecycle

- Room: current draft/active plan, blocks, states; one singleton dated closure record with nullable `selfAssessmentPercent`. Plan deletion cascades to blocks. Separate weekly_goals and weekly_reviews tables retain Time Manager data. No daily activity archive or carryover model. The legacy selfAssessmentPercent database column now holds automatic completion scores; migration clears legacy ratings while retaining closure dates.
- DataStore: morning prompt minute, notification preference, ticking-seconds preference, and planner mode.
- Closure record and plan deletion use a single Room transaction. Alarm reconciliation happens after commit and is repeated on launch/resume for crash recovery.
- Reconcile on launch, resume, foreground date checks, midnight alarm, device time/timezone/date changes, boot, and before every alarm/notification action. Every mutation rechecks the plan ID and local date inside its transaction.
- Notification content opens the current day. Stale payloads never update a different plan. Alerts are inexact platform alarms and may be delayed by Android battery policies.
- Daily database data is excluded from cloud/device backup. No network service or transcript retention is required. Dictation uses the device's speech input activity.

## Release checks

| Test | Expected result |
|---|---|
| Complete 7 of 10 activities, close, open next local date | Blank itinerary; Yesterday’s completion · 70%; no old daily activity details |
| Close with no activities completed | Next day displays 0% |
| Close an empty plan | Next day is blank, with no score |
| Leave a draft or active plan open past midnight | Plan expires; next day is blank, with no new score |
| Skip a full day after submitting a score | Older score expires |
| Flexible activity cannot fit after fixed appointment | No free slot left today; can leave unfinished; visible only in today's overview |
| Tap old transition notification after midnight | Current day opens; its plan is unchanged |
| Close and restart same date | Today is closed; alerts remain cancelled |
| Invalid weekly target or achieved amount | Goal save disabled; repository rejects invalid values |
| Device time/timezone changes | Current local date is reconciled before actions |
| Restart after closure transaction but before alarm cleanup | Launch cancels stale alerts and notifications |

Release gate: the user can plan, follow, adjust, and close one day. The next day opens with an empty itinerary and, when available, one number from yesterday: the automatic completion percentage.

Additional release checks: weekly goals persist after daily closure and restart; month boundaries and leap years cover all dates once; reassessment reflects edited progress; v1 database upgrades retain daily plans and closure status.
