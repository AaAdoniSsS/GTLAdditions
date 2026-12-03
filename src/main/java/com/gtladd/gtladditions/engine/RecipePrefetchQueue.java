package com.gtladd.gtladditions.engine;

import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.api.recipe.GTRecipeType;

import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;

/**
 * 后台虚拟线程只读全局静态配方表（注册后只读），按轮换游标展开后放进无锁队列；
 * 主线程 {@code poll()} 拿到候选后仍走完整的匹配/扣料链。
 *
 * <p>
 * <b>绝不</b>在虚拟线程里碰 ME 样板部件、handler、能量容器、{@code matchRecipeInput} /
 * {@code handleTickRecipeIO} —— 那些是世界状态，只能在服务器主线程。
 *
 * <p>
 * 一台机器一条虚拟线程，拆掉/失形时退出。
 */
final class RecipePrefetchQueue {

    /** 队列最大积压：超了就不再展开，防止配方表几千条把内存吃满。 */
    private static final int MAX_QUEUE = 256;

    /** 虚拟线程两轮预取之间的 park 时间（纳秒）；只为让出 CPU，不需要精确计时。 */
    private static final long IDLE_PARK_NANOS = 50_000L;

    private final ConcurrentLinkedQueue<GTRecipe> queue = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean enabled = new AtomicBoolean(true);

    /** 主线程写入「本轮该预取哪几张表」的快照；虚拟线程只读引用，不读世界状态。 */
    private volatile List<GTRecipeType> scanTypes = List.of();

    /** 每轮展开后重排用的轮换游标（虚拟线程独占，无需同步）。 */
    private int rotate = 0;

    /** 全写 java.lang.Thread：本包有同名的 {@link ConcurrentRecipeEngine.Thread}，不能裸写 Thread。 */
    private volatile java.lang.Thread worker;

    /** 主线程每 tick 调一次：按需启动 / 停止虚拟线程。 */
    void tick(boolean needPrefetch) {
        if (needPrefetch && enabled.get() && running.compareAndSet(false, true)) {
            startWorker();
        } else if (!needPrefetch && running.getAndSet(false)) {
            stopWorker();
        }
    }

    /**
     * 直接写 {@code Thread.ofVirtual()} 编译不过。但整合包实跑 Java 21.0.12（已查证），
     * 运行时反射调用完全可用。反射只在启动线程时做一次，不在热路径，开销可忽略。
     * 任何失败（Java 17 环境 / API 缺失）都退回「不预取」，由 BatchFinder 原扫描兜底，功能不丢。
     */
    private void startWorker() {
        try {
            // 等价于 Thread.ofVirtual().name("gtlmodular-recipe-prefetch").unstarted(runnable)
            Class<?> threadClass = java.lang.Thread.class;
            java.lang.reflect.Method ofVirtual = threadClass.getMethod("ofVirtual");
            Object builder = ofVirtual.invoke(null);
            java.lang.reflect.Method name = builder.getClass().getMethod("name", String.class);
            name.invoke(builder, "gtlmodular-recipe-prefetch");
            java.lang.reflect.Method unstarted = builder.getClass().getMethod("unstarted", Runnable.class);
            java.lang.Thread t = (java.lang.Thread) unstarted.invoke(builder, (Runnable) this::runLoop);
            this.worker = t;
            t.start();
        } catch (RuntimeException | ReflectiveOperationException | LinkageError ignored) {
            running.set(false);
            this.worker = null;
        }
    }

    private void stopWorker() {
        java.lang.Thread t = this.worker;
        this.worker = null;
        if (t != null) {
            LockSupport.unpark(t);
        }
    }

    private void runLoop() {
        try {
            while (running.get()) {
                List<GTRecipeType> types = this.scanTypes;
                boolean didWork = false;
                if (!types.isEmpty() && queue.size() < MAX_QUEUE) {
                    for (GTRecipeType type : types) {
                        if (type == null) {
                            continue;
                        }
                        List<GTRecipe> recipes = BatchFinder.recipesFor(type);
                        if (recipes == null || recipes.isEmpty()) {
                            continue;
                        }
                        int n = recipes.size();
                        // 从轮换游标开始扫，避免每轮都从头把同一批配方塞满队列。
                        int start = rotate % n;
                        int room = MAX_QUEUE - queue.size();
                        for (int k = 0; k < n && running.get() && room > 0; k++) {
                            GTRecipe recipe = recipes.get((start + k) % n);
                            if (recipe == null || recipe.isFuel()) {
                                continue;
                            }
                            if (queue.offer(recipe)) {
                                didWork = true;
                                room--;
                            }
                        }
                        rotate = (start + 1) % n;
                    }
                }
                if (!didWork) {
                    LockSupport.parkNanos(IDLE_PARK_NANOS);
                }
            }
        } catch (Throwable ignored) {
            // 后台线程任何异常都不能冒出去（uncaught 会刷日志）；退回不预取。
        } finally {
            running.set(false);
        }
    }

    /**
     * 主线程设置预取范围（只写引用，配方表对象是全局只读的）。
     *
     * <p>
     * 让虚拟线程读到的 {@code scanTypes} 引用保持稳定。
     */
    void setScanTypes(GTRecipeType[] types) {
        int n = types == null ? 0 : types.length;
        List<GTRecipeType> cur = this.scanTypes;
        if (n == 0) {
            if (!cur.isEmpty()) {
                this.scanTypes = List.of();
            }
            return;
        }
        if (cur.size() == n) {
            boolean same = true;
            for (int i = 0; i < n; i++) {
                if (cur.get(i) != types[i]) {
                    same = false;
                    break;
                }
            }
            if (same) {
                return;
            }
        }
        this.scanTypes = List.of(types);
    }

    /** 主线程取一条预取候选；空了返回 null，由调用方回退原扫描。 */
    GTRecipe poll() {
        return queue.poll();
    }

    /** 切模式 / 拆机 / 结构失形：清空队列并停线程。 */
    void reset() {
        enabled.set(false);
        running.set(false);
        java.lang.Thread t = this.worker;
        this.worker = null;
        if (t != null) {
            LockSupport.unpark(t);
        }
        queue.clear();
        scanTypes = List.of();
    }

    /** 重新启用（切回独立线程开时）。 */
    void enable() {
        enabled.set(true);
    }
}
