/*
 * Copyright (C) 2008-2009, Google Inc.
 * Copyright (C) 2008, Shawn O. Pearce <spearce@spearce.org> and others
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Distribution License v. 1.0 which is available at
 * https://www.eclipse.org/org/documents/edl-v10.php.
 *
 * SPDX-License-Identifier: BSD-3-Clause
 */
package org.eclipse.jgit.lib;

import java.util.zip.Inflater;

/**
 * rumb: замена InflaterCache из JGit для Android — без кэша.
 * <p>
 * На Android {@code InflaterInputStream.close()} закрывает и чужой Inflater
 * ("Android-changed: Unconditionally close external inflaters"). JGit читает
 * большие объекты (больше streamFileThreshold) через такой поток и после
 * закрытия возвращает Inflater в свой кэш: кэш раздаёт уже закрытый, и
 * следующее чтение падает с "NullPointerException: Inflater has been closed".
 * Здесь каждый get — новый Inflater, release — end(); end() повторно безопасен.
 * Исходный класс вырезан из jar JGit в OsmAnd/build.gradle (jgitForAndroid).
 */
public class InflaterCache {
	public static Inflater get() {
		return new Inflater(false);
	}

	public static void release(Inflater i) {
		if (i != null)
			i.end();
	}

	private InflaterCache() {
		throw new UnsupportedOperationException();
	}
}
