package com.winx.tools.benchmark.logic;

/** The measured tests (SRS 7.2) with their reference values: an average 2020 PC scores about 1000. */
public enum BenchTest {

    CPU_SINGLE(Block.CPU, "CPU · ОДНО ЯДРО", "Один поток: SHA-256, простые числа, матрицы, сжатие", "очк.", true),
    CPU_MULTI(Block.CPU, "CPU · ВСЕ ЯДРА", "Те же задачи во всех потоках сразу", "очк.", true),
    RAM_BANDWIDTH(Block.RAM, "RAM · СКОРОСТЬ", "Копирование больших массивов", "GB/s", true),
    RAM_LATENCY(Block.RAM, "RAM · ЗАДЕРЖКА", "Случайные переходы по памяти", "ns", false),
    DISK_WRITE(Block.DISK, "ДИСК · ЗАПИСЬ", "Последовательная запись большого файла", "MB/s", true),
    DISK_READ(Block.DISK, "ДИСК · ЧТЕНИЕ", "Последовательное чтение того же файла", "MB/s", true),
    DISK_RANDOM(Block.DISK, "ДИСК · СЛУЧАЙНЫЕ 4K", "Чтение и запись блоков по 4 KB в случайных местах", "IOPS", true),
    DISK_RANDOM_Q32(Block.DISK, "ДИСК · 4K ОЧЕРЕДЬ 32", "Чтение блоков по 4 KB в 32 потока сразу — так раскрываются NVMe-диски", "IOPS", true);

    public enum Block {
        CPU("CPU"), RAM("RAM"), DISK("ДИСК");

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
