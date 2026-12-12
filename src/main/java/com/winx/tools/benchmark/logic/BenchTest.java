package com.winx.tools.benchmark.logic;

import static com.winx.core.L.tr;

/** The measured tests (SRS 7.2) with their reference values: an average 2020 PC scores about 1000. */
public enum BenchTest {

    CPU_SINGLE(Block.CPU, tr("CPU · ОДНО ЯДРО"), tr("Один поток: SHA-256, простые числа, матрицы, сжатие"), tr("очк."), true),
    CPU_MULTI(Block.CPU, tr("CPU · ВСЕ ЯДРА"), tr("Те же задачи во всех потоках сразу"), tr("очк."), true),
    RAM_BANDWIDTH(Block.RAM, tr("RAM · СКОРОСТЬ"), tr("Копирование больших массивов"), "GB/s", true),
    RAM_LATENCY(Block.RAM, tr("RAM · ЗАДЕРЖКА"), tr("Случайные переходы по памяти"), "ns", false),
    DISK_WRITE(Block.DISK, tr("ДИСК · ЗАПИСЬ"), tr("Последовательная запись большого файла"), "MB/s", true),
    DISK_READ(Block.DISK, tr("ДИСК · ЧТЕНИЕ"), tr("Последовательное чтение того же файла"), "MB/s", true),
    DISK_RANDOM(Block.DISK, tr("ДИСК · СЛУЧАЙНЫЕ 4K"), tr("Чтение и запись блоков по 4 KB в случайных местах"), "IOPS", true),
    DISK_RANDOM_Q32(Block.DISK, tr("ДИСК · 4K ОЧЕРЕДЬ 32"), tr("Чтение блоков по 4 KB в 32 потока сразу — так раскрываются NVMe-диски"), "IOPS", true);

    public enum Block {
        CPU("CPU"), RAM("RAM"), DISK(tr("ДИСК"));

        private final String label;

        Block(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private final Block block;
    private final String title;
    private final String about;
    private final String unit;
    private final boolean higherIsBetter;

    BenchTest(Block block, String title, String about, String unit, boolean higherIsBetter) {
        this.block = block;
        this.title = title;
        this.about = about;
        this.unit = unit;
        this.higherIsBetter = higherIsBetter;
    }

    public Block block() { return block; }
    public String title() { return title; }
    public String about() { return about; }
    public String unit() { return unit; }
    public boolean higherIsBetter() { return higherIsBetter; }
}
