package llms.devs.a2a.server.instance;

import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.util.TypeLiteral;
import org.springframework.beans.factory.ObjectProvider;
import java.lang.annotation.Annotation;
import java.util.Iterator;

/**
 * A bridge wrapper converting Spring's ObjectProvider into CDI's Instance interface.
 */
public class SpringCdiInstanceBridge<T> implements Instance<T> {

    private final ObjectProvider<T> provider;

    public SpringCdiInstanceBridge(ObjectProvider<T> provider) {
        this.provider = provider;
    }

    @Override
    public T get() {
        return provider.getObject();
    }

    @Override
    public Iterator<T> iterator() {
        return provider.iterator();
    }

    @Override
    public Instance<T> select(Annotation... qualifiers) {
        // Implement if the library uses dynamic qualifier selection,
        // otherwise return 'this' or throw UnsupportedOperationException if unused.
        return this;
    }

    @Override
    public boolean isUnsatisfied() {
        return provider.getIfAvailable() == null;
    }

    @Override
    public boolean isAmbiguous() {
        // Spring throws an exception on getObject() if ambiguous, adjust as needed
        return false;
    }

    @Override
    public void destroy(T instance) {
        // Spring handles bean destruction through its own lifecycle
    }

    // Implement other required boilerplate default methods from Instance<T>
    @Override
    public <U extends T> Instance<U> select(Class<U> subtype, Annotation... qualifiers) {
        return null;
    }

    @Override
    public <U extends T> Instance<U> select(TypeLiteral<U> subtype, Annotation... qualifiers) {
        return null;
    }

    @Override
    public Handle<T> getHandle() {
        return null;
    }

    @Override
    public Iterable<Handle<T>> handles() {
        return null;
    }
}
