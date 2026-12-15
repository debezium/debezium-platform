/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.domain.views.refs;

import com.blazebit.persistence.view.EntityView;

import io.debezium.platform.data.model.VaultEntity;
import io.debezium.platform.domain.views.base.NamedView;

/**
 * A vault as a resource bound to it sees it: its name, which references carry, and the path a
 * pipeline reads it at. Never a value.
 */
@EntityView(VaultEntity.class)
public interface VaultReference extends NamedView {

    String getPath();
}
