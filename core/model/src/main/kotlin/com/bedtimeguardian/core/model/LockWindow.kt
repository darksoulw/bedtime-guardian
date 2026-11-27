package com.bedtimeguardian.core.model

import com.bedtimeguardian.core.time.TimeWindow

/** 锁定时段。左闭右开，跨天窗口由开始日 + 1 天计算结束时刻。 */
typealias LockWindow = TimeWindow
