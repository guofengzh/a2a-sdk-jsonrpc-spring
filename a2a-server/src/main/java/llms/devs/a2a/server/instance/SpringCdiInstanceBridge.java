package llms.devs.a2a.server.instance;

import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.util.TypeLiteral;
import org.springframework.beans.factory.ObjectProvider;

import java.lang.annotation.Annotation;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * A bridge wrapper converting Spring's ObjectProvider (or a resolved list of beans)
 * into Jakarta CDI's Instance interface for A2A SDK compatibility.
 */
public class SpringCdiInstanceBridge<T> implements Instance<T> {

    private final List<T> beans;

    public SpringCdiInstanceBridge(ObjectProvider<T> provider) {
        this.beans = (provider == null) ? Collections.emptyList() : provider.orderedStream().toList();
    }

    public SpringCdiInstanceBridge(List<T> beans) {
        this.beans = (beans == null) ? Collections.emptyList() : List.copyOf(beans);
    }

    public static <T> Instance<T> ofSingle(T bean) {
        return new SpringCdiInstanceBridge<>(bean == null ? Collections.emptyList() : List.of(bean));
    }

    public static <T> Instance<T> empty() {
        return new SpringCdiInstanceBridge<>(Collections.emptyList());
    }

    @Override
    public T get() {
        if (beans.isEmpty()) {
            throw new NoSuchElementException("Unsatisfied dependency: no matching Spring bean found");
        }
        if (beans.size() > 1) {
            throw new IllegalStateException("Ambiguous dependency: expected 1 bean but found " + beans.size());
        }
        return beans.get(0);
    }

    @Override
    public Iterator<T> iterator() {
        return beans.iterator();
    }

    @Override
    public boolean isUnsatisfied() {
        return beans.isEmpty();
    }

    @Override
    public boolean isAmbiguous() {
        return beans.size() > 1;
    }

    @Override
    public void destroy(T instance) {
        // Spring manages bean destruction lifecycle
    }

    @Override
    public Instance<T> select(Annotation... qualifiers) {
        return this;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <U extends T> Instance<U> select(Class<U> subtype, Annotation... qualifiers) {
        List<U> matching = beans.stream()
                .filter(subtype::isInstance)
                .map(b -> (U) b)
                .toList();
        return new SpringCdiInstanceBridge<>(matching);
    }

    @Override
    public <U extends T> Instance<U> select(TypeLiteral<U> subtype, Annotation... qualifiers) {
        throw new UnsupportedOperationException("TypeLiteral selection is not supported in SpringCdiInstanceBridge");
    }

    @Override
    public Handle<T> getHandle() {
        throw new UnsupportedOperationException("Handle is not supported in SpringCdiInstanceBridge");
    }

    @Override
    public Iterable<Handle<T>> handles() {
        return Collections.emptyList();
    }
}