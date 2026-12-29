package ru.gosha.akvilontv;
/** Functional callback available on API23; avoids java.util.function API24. */
interface CompatConsumer<T> { void accept(T value); }
