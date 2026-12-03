package bg.laptops.tracker.repository;

/** Договорните тестове върху in-memory имплементацията. */
class InMemoryPriceRepositoryTest extends PriceRepositoryContract {
    @Override
    protected PriceRepository createEmptyRepository() {
        return new InMemoryPriceRepository();
    }
}
